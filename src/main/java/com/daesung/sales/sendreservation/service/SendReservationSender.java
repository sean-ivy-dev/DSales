package com.daesung.sales.sendreservation.service;

import com.daesung.sales.common.mail.MailAttachment;
import com.daesung.sales.common.mail.MailService;
import com.daesung.sales.sendreservation.config.SendReservationProperties;
import com.daesung.sales.sendreservation.entity.SendChannel;
import com.daesung.sales.sendreservation.entity.SendReservation;
import com.daesung.sales.sendreservation.entity.SendReservationFile;
import com.daesung.sales.sendreservation.entity.SendReservationTarget;
import com.daesung.sales.sendreservation.entity.SendTargetStatus;
import com.daesung.sales.sendreservation.repository.SendReservationRepository;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 예약발송 — <b>때가 되면 서버가 대신 보낸다</b>. 「PC 가 꺼져 있어도」가 이 클래스다.
 *
 * <p>‼️<b>서버가 둘이다</b>(운영·시험, 같은 배포). 둘 다 같은 예약을 본다 →
 * {@code PENDING → SENDING} <b>조건부 UPDATE</b> 로 집고, 바뀐 행이 1인 쪽만 보낸다.
 * 읽고-판단하고-쓰면 그 사이에 상대가 끼어들어 <b>같은 건이 두 번 나간다.</b>
 *
 * <p>‼️<b>건별로 끊어서 커밋한다</b> — 500 통 중 300번째에서 실패해도 앞 299통의 결과가 남아야 한다.
 * 한 트랜잭션으로 묶으면 다 날아가고, 다시 돌리면 <b>앞 299통이 두 번 간다.</b>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SendReservationSender {

    private final SendReservationRepository repository;
    private final SendReservationProperties properties;
    private final MailService mailService;
    private final AligoClient aligoClient;

    /** 호스트명 — 어느 서버가 집었는지 남긴다. 못 읽으면 빈 값 대신 표시를 남긴다. */
    private final String host = resolveHost();

    /**
     * 보낼 때가 된 예약을 집어 보낸다. 배치가 1분마다 부른다.
     *
     * @return 이번에 보낸 건 수
     */
    public int sendDue() {
        if (!properties.enabled()) {
            return 0;
        }
        releaseStuck();

        LocalDateTime now = LocalDateTime.now();
        List<Long> due = repository.findDueIds(now, PageRequest.of(0, properties.batchSize()));

        int done = 0;
        for (Long id : due) {
            // ★집는 것과 보내는 것을 나눈다 — 집기는 짧은 트랜잭션이어야 다른 서버를 오래 막지 않는다.
            if (repository.claim(id, host, LocalDateTime.now()) != 1) {
                continue;   // 상대가 먼저 집었다. 그냥 넘어간다.
            }
            try {
                sendOne(id);
                done++;
            } catch (RuntimeException e) {
                // ‼️한 건이 터져도 나머지는 계속 보낸다. 사유는 그 건에 적는다.
                // ‼️**로그 본문에 값을 끼워 넣지 않는다.**
                //   밖에서 온 글자에 줄바꿈이 섞이면 한 줄이 여러 줄로 쪼개져 로그를 읽는 쪽이 속는다
                //   (정적분석이 이 클래스를 통째로 잡는다 — 값을 하나라도 끼우면 다시 걸린다).
                //   ★무엇이 왜 실패했는지는 **예약 줄에 남는다**(상태 · 실패 사유) —
                //     그게 담당자가 보는 기록이고, 로그는 스택을 남기는 자리다.
                log.warn("예약발송 실패", e);
                markFailed(id, e.getMessage());
            }
        }
        return done;
    }

    /**
     * ‼️집어 간 채로 멈춘 건을 되돌린다 — 서버가 죽거나 배포로 내려가면 생긴다.
     * 그대로 두면 <b>영영 안 나간다.</b>
     */
    @Transactional
    public void releaseStuck() {
        LocalDateTime before = LocalDateTime.now().minusMinutes(properties.stuckMinutes());
        for (Long id : repository.findStuckIds(before)) {
            repository.findById(id).ifPresent(r -> {
                // 집어 간 서버 이름은 DB 에 남아 있다 — 로그에 또 적지 않는다(위와 같은 이유).
                // 어느 건인지는 DB 에 남아 있다(claimed_by · claimed_at) — 로그에 또 적지 않는다.
                log.warn("예약발송 — 집어 간 채로 멈춘 건을 되돌린다");
                r.releaseClaim();
            });
        }
    }

    /**
     * 한 건을 보낸다. <b>자기 트랜잭션</b>으로 돈다 — 다른 건의 결과를 끌고 가지 않는다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sendOne(Long id) {
        SendReservation r = repository.findWithTargets(id).orElseThrow();

        // ‼️보관 기간이 지나 **내용이 비워진 첨부**가 붙어 있으면 보내지 않는다 —
        //   첨부 빠진 메일이 나가는 것이 더 나쁘다. 담당자가 다시 올려 새로 걸어야 한다.
        for (SendReservationFile f : r.getFiles()) {
            if (f.getPurgedAt() != null || f.content().length == 0) {
                r.fail("첨부 보관 기간이 지나 파일 내용이 없습니다. 첨부를 다시 올려 새로 예약해 주세요.");
                return;
            }
        }
        List<MailAttachment> mails = (r.getChannel() == SendChannel.EMAIL)
                ? readAttachments(r) : List.of();
        SendReservationFile smsImage = (r.getChannel() == SendChannel.EMAIL)
                ? null : firstImage(r);

        String subject = withPrefix(r.getTitle());
        int sent = 0;
        int fail = 0;
        int blocked = 0;

        for (SendReservationTarget t : r.getTargets()) {
            if (t.getStatus() == SendTargetStatus.SKIPPED) {
                continue;   // 등록할 때 이미 걸러 둔 줄이다(형식·중복).
            }
            boolean email = r.getChannel() == SendChannel.EMAIL;

            // ‼️시험 서버 차단 — 허용 목록 밖이면 보내지 않고 **그 사실을 남긴다**.
            //   조용히 삼키면 담당자는 보냈다고 믿는다.
            if (!properties.allowed(t.getRecipient(), email)) {
                t.blocked();
                blocked++;
                continue;
            }
            try {
                if (email) {
                    MailService.MailResult res =
                            mailService.send(t.getRecipient(), null, subject, r.getBody(), mails, false);
                    if (res.sent()) {
                        t.sent();
                        sent++;
                    } else {
                        t.failed(res.message());
                        fail++;
                    }
                } else {
                    String err = aligoClient.send(r.getSender(), subject, r.getBody(),
                            t.getRecipient(),
                            smsImage == null ? null : smsImage.getFileName(),
                            smsImage == null ? null : smsImage.content(),
                            properties.smsTestMode());
                    if (err == null) {
                        t.sent();
                        sent++;
                    } else {
                        t.failed(err);
                        fail++;
                    }
                }
            } catch (RuntimeException e) {
                t.failed(e.getMessage());
                fail++;
            }
        }
        r.finish(sent, fail, blocked);
        log.info("예약발송 한 건 끝");
    }

    @Transactional
    public void markFailed(Long id, String reason) {
        repository.findById(id).ifPresent(r -> r.fail(reason));
    }

    /** 시험 서버는 제목 앞에 표시를 붙여 받는 사람이 바로 알게 한다. */
    private String withPrefix(String title) {
        String t = title == null ? "" : title;
        String p = properties.subjectPrefix();
        return p.isBlank() ? t : (p + " " + t).trim();
    }

    private static List<MailAttachment> readAttachments(SendReservation r) {
        List<MailAttachment> out = new ArrayList<>();
        for (SendReservationFile f : r.getFiles()) {
            out.add(new MailAttachment(f.getFileName(), f.content()));
        }
        return out;
    }

    /** ‼️문자는 이미지 1개만 나간다(알리고 제약). 여럿이면 첫 번째만 쓴다. */
    private static SendReservationFile firstImage(SendReservation r) {
        return r.getFiles().isEmpty() ? null : r.getFiles().get(0);
    }

    private static String resolveHost() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown-host";
        }
    }
}
