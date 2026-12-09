package com.daesung.sales.sendreservation.service;

import com.daesung.sales.common.audit.CurrentAuditor;
import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import com.daesung.sales.sendreservation.config.SendReservationProperties;
import com.daesung.sales.sendreservation.dto.SendReservationCreateRequest;
import com.daesung.sales.sendreservation.dto.SendReservationResponse;
import com.daesung.sales.sendreservation.entity.SendChannel;
import com.daesung.sales.sendreservation.entity.SendReservation;
import com.daesung.sales.sendreservation.entity.SendReservationStatus;
import com.daesung.sales.sendreservation.entity.SendReservationTarget;
import com.daesung.sales.sendreservation.repository.SendReservationRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 예약발송 — 등록 · 수정 · 취소 · 조회.
 *
 * <p>실제 발송은 {@link SendReservationSender} 가 한다. 여기서는 <b>받아 적는 것까지</b>다.
 *
 * <p>★<b>등록할 때 최대한 거른다</b> — 보낼 때 가서 틀리면 담당자는 몇 시간 뒤에나 안다.
 * 문자 길이·발신번호 모양·지난 시각·중복 수신처를 여기서 본다.
 */
@Service
@RequiredArgsConstructor
public class SendReservationService {

    private final SendReservationRepository repository;
    private final SendReservationProperties properties;
    private final CurrentAuditor currentAuditor;
    private final org.springframework.context.ApplicationEventPublisher events;

    /**
     * ‼️<b>트랜잭션 안에서 DTO 로 바꿔 돌려준다.</b> 엔티티를 그대로 내보내면
     * 컨트롤러가 수신처·첨부를 읽을 때 세션이 이미 닫혀 있어 <b>500 이 난다</b>
     * (처음에 그렇게 만들었다가 수정·취소가 통째로 500 이었다).
     */
    @Transactional
    public SendReservationResponse create(SendReservationCreateRequest req) {
        // ‼️같은 열쇠로 또 오면 **이미 받은 건을 그대로 돌려준다** — 두 번 등록하지 않는다.
        //   응답이 끊겨 담당자가 다시 눌렀을 때 같은 메일이 두 번 나가는 것을 막는 자리다.
        String key = trimToNull(req.requestKey());
        if (key != null) {
            SendReservation already = repository.findByRequestKey(key).orElse(null);
            if (already != null) {
                return SendReservationResponse.detail(already);
            }
        }
        // ★시각을 안 주면 **바로 보내기**다. 「지금 시각 예약」으로 받아 같은 길로 처리한다.
        boolean immediate = req.scheduledAt() == null;
        LocalDateTime when = immediate ? LocalDateTime.now() : req.scheduledAt();

        validate(req.channel(), req.title(), req.body(), req.sender(), immediate ? null : when);

        SendReservation r = SendReservation.of(req.channel(), trimToNull(req.title()), req.body(),
                req.sender().trim(), trimToNull(req.senderName()), when,
                immediate, key, trimToNull(req.sentFrom()), currentAuditor.username());
        buildTargets(req.channel(), req.targets()).forEach(r::addTarget);

        if (r.getTargets().isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "보낼 수 있는 수신처가 하나도 없습니다. 주소·번호 형식을 확인하세요.");
        }
        SendReservation saved = repository.save(r);

        // ‼️**커밋된 뒤에** 보내라고 알린다. 커밋 전에 알리면 발송기가 아직 없는 줄을 찾는다.
        if (immediate) {
            events.publishEvent(new ImmediateSendEvent(saved.getId()));
        }
        return SendReservationResponse.detail(saved);
    }

    /** 바로 보내기 — 커밋된 뒤 곧바로 집어 보내라는 신호. */
    public record ImmediateSendEvent(Long reservationId) {
    }

    /**
     * 저장된 예약을 고친다(예약 목록의 [수정]).
     *
     * <p>‼️<b>대기 상태에서만</b> 된다. 나가는 중이거나 이미 나간 건을 고치면
     * 보낸 내용과 기록이 달라진다 — 그때는 취소하고 새로 걸어야 한다.
     */
    @Transactional
    public SendReservationResponse edit(Long id, SendReservationCreateRequest req) {
        SendReservation r = get(id);
        assertEditable(r, "수정");

        if (r.getChannel() != req.channel()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "발송 수단은 바꿀 수 없습니다. 취소하고 새로 예약하세요.");
        }
        validate(req.channel(), req.title(), req.body(), req.sender(), req.scheduledAt());

        r.edit(trimToNull(req.title()), req.body(), req.sender().trim(),
                trimToNull(req.senderName()),
                req.scheduledAt() == null ? LocalDateTime.now() : req.scheduledAt(),
                currentAuditor.username());
        r.replaceTargets(buildTargets(req.channel(), req.targets()));

        if (r.getTargets().isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "보낼 수 있는 수신처가 하나도 없습니다. 주소·번호 형식을 확인하세요.");
        }
        return SendReservationResponse.detail(r);
    }

    @Transactional
    public SendReservationResponse cancel(Long id) {
        SendReservation r = get(id);
        assertEditable(r, "취소");
        r.cancel(currentAuditor.username());
        return SendReservationResponse.detail(r);
    }

    @Transactional(readOnly = true)
    public Page<SendReservationResponse> search(SendChannel channel, SendReservationStatus status,
                                        LocalDateTime from, LocalDateTime to,
                                        String keyword, Pageable pageable) {
        String kw = (keyword == null || keyword.isBlank())
                ? null : "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
        return repository.search(channel, status, from, to, kw, withDefaultSort(pageable))
                .map(SendReservationResponse::summary);
    }

    /**
     * ‼️정렬을 안 주면 <b>페이지마다 순서가 달라진다</b> — 2쪽에서 1쪽에 봤던 줄이 또 나온다.
     * 보낼 시각 늦은 것부터가 담당자가 기대하는 순서다(막 건 예약이 맨 위).
     */
    private static Pageable withDefaultSort(Pageable pageable) {
        if (pageable.getSort().isSorted()) {
            return pageable;
        }
        return org.springframework.data.domain.PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(),
                org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Order.desc("scheduledAt"),
                        org.springframework.data.domain.Sort.Order.desc("id")));
    }

    @Transactional(readOnly = true)
    public SendReservationResponse detail(Long id) {
        return SendReservationResponse.detail(repository.findWithTargets(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "예약을 찾을 수 없습니다. id=" + id)));
    }

    private SendReservation get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "예약을 찾을 수 없습니다. id=" + id));
    }

    /** ‼️나간 건은 손대지 않는다. 무엇이 막혔는지 사유에 상태를 적어 담당자가 알게 한다. */
    private static void assertEditable(SendReservation r, String what) {
        if (!r.getStatus().editable()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "지금은 " + what + "할 수 없습니다(현재 상태: " + r.getStatus().label() + ")."
                            + " 대기 중인 예약만 " + what + "됩니다.");
        }
    }

    private void validate(SendChannel channel, String title, String body,
                          String sender, LocalDateTime scheduledAt) {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "예약발송이 꺼져 있습니다. 서버 설정(daesung.send-reservation.enabled)을 확인하세요.");
        }
        if (scheduledAt != null && scheduledAt.isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "보낼 시각이 이미 지났습니다. 지금보다 뒤 시각으로 넣어 주세요.");
        }
        if (channel == SendChannel.EMAIL) {
            if (title == null || title.isBlank()) {
                throw new BusinessException(ErrorCode.INVALID_INPUT,
                        "이메일은 제목이 있어야 합니다.");
            }
            if (!looksLikeEmail(sender)) {
                throw new BusinessException(ErrorCode.INVALID_INPUT,
                        "보내는 사람이 이메일 주소 형식이 아닙니다: " + sender);
            }
            return;
        }
        // 문자 — 길이와 발신번호를 여기서 막는다. 보낼 때 알면 늦다.
        int bytes = body.getBytes(StandardCharsets.UTF_8).length;
        if (body.length() > SendReservation.SMS_BODY_MAX || bytes > 2000) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "문자는 최대 " + SendReservation.SMS_BODY_MAX + "자(2000byte)까지 보낼 수 있습니다"
                            + " (지금 " + body.length() + "자 · " + bytes + "byte).");
        }
        String digits = SendReservationProperties.digits(sender);
        if (digits.length() < 9 || digits.length() > 12) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "발신번호가 전화번호 형식이 아닙니다: " + sender);
        }
    }

    /**
     * 수신처를 다듬는다.
     *
     * <p>★<b>같은 수신처가 겹치면 한 번만</b> 보낸다(지금 발송 화면과 같다).
     * 형식이 아닌 줄은 버리지 않고 <b>「건너뜀」으로 남긴다</b> — 조용히 사라지면
     * 담당자는 보낸 줄 안다.
     */
    private static List<SendReservationTarget> buildTargets(
            SendChannel channel, List<SendReservationCreateRequest.Target> raw) {

        List<SendReservationTarget> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (SendReservationCreateRequest.Target t : raw) {
            String recipient = t.recipient() == null ? "" : t.recipient().trim();
            String name = trimToNull(t.displayName());

            if (recipient.isEmpty()) {
                continue;
            }
            boolean email = channel == SendChannel.EMAIL;
            String key = email
                    ? recipient.toLowerCase(Locale.ROOT)
                    : SendReservationProperties.digits(recipient);
            String stored = email ? recipient : key;

            SendReservationTarget target = SendReservationTarget.of(stored, name);

            if (email && !looksLikeEmail(recipient)) {
                target.skipped("이메일 주소 형식이 아닙니다");
            } else if (!email && (key.length() < 9 || key.length() > 12)) {
                target.skipped("전화번호 형식이 아닙니다");
            } else if (!seen.add(key)) {
                target.skipped("같은 수신처가 중복되어 한 번만 보냅니다");
            }
            out.add(target);
        }
        return out;
    }

    /**
     * 이메일 모양인지. 지금 발송 화면이 보는 것과 같은 수준으로 본다 —
     * 빈 값 · {@code @} 가 없거나 둘 이상 · 아이디나 도메인이 비었거나 · 도메인에 점이 없는 경우.
     */
    static boolean looksLikeEmail(String s) {
        if (s == null) {
            return false;
        }
        String v = s.trim();
        int at = v.indexOf('@');
        if (at <= 0 || at != v.lastIndexOf('@') || at == v.length() - 1) {
            return false;
        }
        String domain = v.substring(at + 1);
        return domain.contains(".")
                && !domain.startsWith(".") && !domain.endsWith(".")
                && !domain.contains("..") && !v.contains(" ");
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String v = s.trim();
        return v.isEmpty() ? null : v;
    }
}
