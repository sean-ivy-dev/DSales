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
import com.daesung.sales.sendreservation.repository.SendReservationTargetRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 예약발송의 <b>트랜잭션 단위</b>들. {@link SendReservationSender} 가 순서대로 부른다.
 *
 * <p>‼️<b>왜 클래스를 갈랐나</b> — 같은 클래스 안에서 부르는 메서드는 프록시를 거치지 않아
 * {@code @Transactional} 이 <b>적용되지 않는다.</b> 한 클래스에 두면 "끊어서 커밋"이
 * 조용히 안 먹고, 중간에 죽었을 때 <b>보낸 사실이 통째로 사라진다</b> — 그게 지금 막으려는 사고다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SendReservationStep {

    private final SendReservationRepository repository;
    private final SendReservationTargetRepository targetRepository;
    private final SendReservationProperties properties;
    private final MailService mailService;
    private final AligoClient aligoClient;
    private final SendRateLimiter rateLimiter;

    /**
     * ‼️집어 간 채로 멈춘 건을 되돌린다 — 서버가 죽거나 배포로 내려가면 생긴다.
     * 그대로 두면 <b>영영 안 나간다.</b>
     *
     * <p>되돌려도 안전한 이유는 <b>이미 보낸 줄이 그 줄에 적혀 있기 때문</b>이다
     * ({@link #prepare} 가 「발송」인 줄을 건너뛴다).
     */
    @Transactional
    public void releaseStuck() {
        LocalDateTime before = LocalDateTime.now().minusMinutes(properties.stuckMinutes());
        for (Long id : repository.findStuckIds(before)) {
            repository.findById(id).ifPresent(r -> {
                log.warn("예약발송 — 집어 간 채로 멈춘 건을 되돌린다");
                r.releaseClaim();
            });
        }
    }

    /**
     * 보낼 준비 — 첨부를 읽고 <b>아직 안 보낸</b> 수신처만 추린다.
     *
     * @return 보낼 것이 없거나 준비 단계에서 실패하면 {@code null}
     */
    @Transactional
    public Prepared prepare(Long id) {
        SendReservation r = repository.findWithTargets(id).orElseThrow();

        // ‼️보관 기간이 지나 **내용이 비워진 첨부**가 붙어 있으면 보내지 않는다 —
        //   첨부 빠진 메일이 나가는 것이 더 나쁘다.
        for (SendReservationFile f : r.getFiles()) {
            if (f.getPurgedAt() != null || f.content().length == 0) {
                r.fail("첨부 보관 기간이 지나 파일 내용이 없습니다. 첨부를 다시 올려 새로 예약해 주세요.");
                return null;
            }
        }
        boolean email = r.getChannel() == SendChannel.EMAIL;
        List<MailAttachment> mails = email ? readAttachments(r) : List.of();
        SendReservationFile image = email ? null : firstImage(r);

        List<Long> ids = new ArrayList<>();
        for (SendReservationTarget t : r.getTargets()) {
            // ‼️**이미 보낸 줄과 등록할 때 걸러 둔 줄은 건너뛴다.**
            //   되돌린 뒤 다시 집었을 때 두 번 나가지 않는 것이 여기에 달려 있다.
            if (t.getStatus() == SendTargetStatus.PENDING) {
                ids.add(t.getId());
            }
        }
        return new Prepared(email, withPrefix(r.getTitle()), r.getBody(), r.getSender(),
                mails,
                image == null ? null : image.getFileName(),
                image == null ? null : image.content(),
                ids);
    }

    /**
     * 수신처 한 줄. <b>자기 트랜잭션</b>으로 돌아 보내자마자 결과가 남는다.
     *
     * <p>‼️여기서 끊어 주지 않으면 중간에 죽었을 때 <b>보낸 사실이 통째로 사라지고</b>,
     * 되돌린 뒤 앞서 보낸 것이 전부 다시 나간다.
     */
    @Transactional
    public void sendToOne(Long targetId, Prepared p) {
        SendReservationTarget t = targetRepository.findById(targetId).orElse(null);
        if (t == null || t.getStatus() != SendTargetStatus.PENDING) {
            return;     // 그 사이 누가 처리했다.
        }
        // ‼️시험 서버 차단 — 허용 목록 밖이면 보내지 않고 **그 사실을 남긴다**.
        if (!properties.allowed(t.getRecipient(), p.email())) {
            t.blocked();
            return;
        }
        try {
            String err = sendWithRetry(t, p);
            if (err == null) {
                t.sent();
            } else {
                t.failed(err);
            }
        } catch (RuntimeException e) {
            t.failed(e.getMessage());
        }
    }

    /**
     * 한 통 보낸다. <b>초당 제한을 지키고</b>, 「너무 빠르다」고 거부당하면 쉬었다 다시 보낸다.
     *
     * <p>‼️<b>다시 보내는 것은 속도 때문일 때만</b>이다. 주소가 틀린 것 같은 사유로 다시 보내면
     * 같은 실패를 반복할 뿐이고, 그 사이 다른 수신처가 밀린다.
     *
     * @return 성공이면 {@code null}, 실패면 사유
     */
    private String sendWithRetry(SendReservationTarget t, Prepared p) {
        SendRateLimiter.Kind kind = p.email()
                ? SendRateLimiter.Kind.EMAIL : SendRateLimiter.Kind.SMS;

        String last = null;
        for (int attempt = 0; attempt <= properties.sendMaxRetry(); attempt++) {
            if (attempt > 0) {
                rateLimiter.backoff(attempt - 1);
            }
            rateLimiter.acquire(kind);

            if (p.email()) {
                // ‼️담당자가 화면에 적은 주소를 **그대로 「보낸 사람」으로** 쓴다.
                //   서버 설정값으로 고정하면 받는 쪽에 보이는 주소가 달라지고
                //   **답장이 담당자에게 가지 않는다**(지금 PC 발송과 달라진다).
                MailService.MailResult res = mailService.send(
                        t.getRecipient(), null, p.subject(), p.body(), p.attachments(),
                        false, p.sender());
                if (res.sent()) {
                    return null;
                }
                last = res.message();
            } else {
                last = aligoClient.send(p.sender(), p.subject(), p.body(), t.getRecipient(),
                        p.imageName(), p.imageContent(), properties.smsTestMode());
                if (last == null) {
                    return null;
                }
            }
            if (!SendRateLimiter.looksThrottled(last)) {
                return last;    // 속도 문제가 아니면 더 해 봐야 같은 결과다.
            }
        }
        return "보내는 쪽이 계속 「너무 빠르다」고 거부했습니다: " + last;
    }

    /** 다 돌았다. 수신처 줄을 세어 건의 결과를 적는다 — 세는 값과 줄이 어긋나지 않게 한다. */
    @Transactional
    public void finishOne(Long id) {
        SendReservation r = repository.findWithTargets(id).orElseThrow();
        int sent = 0;
        int fail = 0;
        int blocked = 0;
        for (SendReservationTarget t : r.getTargets()) {
            switch (t.getStatus()) {
                case SENT -> sent++;
                case FAILED -> fail++;
                case BLOCKED -> blocked++;
                default -> { }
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

    /** 한 건을 보내는 데 필요한 것 — 트랜잭션을 끊어도 들고 다닐 수 있게 값으로 모은다. */
    public record Prepared(boolean email, String subject, String body, String sender,
                           List<MailAttachment> attachments,
                           String imageName, byte[] imageContent,
                           List<Long> targetIds) {
    }
}
