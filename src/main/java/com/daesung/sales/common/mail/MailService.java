package com.daesung.sales.common.mail;

import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.common.exception.ErrorCode;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * 메일 발송. 근거: 9/27 회의 A-4(항목 13·17) —
 * "이메일 기능 누락 — 통합매출조회·외상매출장조회 이메일 버튼 없음 → 추가(기존 매출프로그램에 있는 기능)".
 *
 * <p>레거시 {@code Common.vb:SendMail(수신1, 수신2, 제목, 본문, 첨부)} 를 그대로 옮긴 것이다.
 * 수신자 둘·참조에 발신자·첨부 하나까지 같은 모양이다.
 *
 * <p>★<b>레거시와 하나만 다르게 한다 — 계정을 소스에 두지 않는다.</b>
 * {@code Common.vb} 에는 SMTP 서버·계정·비밀번호가 문자열로 박혀 있었다. 소스를 받은 사람은
 * 누구나 회사 메일로 발송할 수 있다는 뜻이다. 같은 값을 쓰더라도 환경변수로만 받는다.
 *
 * <p>★<b>실패를 삼키지 않는다.</b> 레거시는 {@code MsgBox} 를 띄우고 {@code False} 를 돌려줬다.
 * 우리는 건별 결과({@link MailResult})를 돌려준다 — 50건 일괄 발송에서 3건이 실패했을 때
 * 어느 거래처인지 알 수 없으면 전부 다시 보내는 수밖에 없다.
 */
@Service
@RequiredArgsConstructor
public class MailService {

    private final MailProperties props;
    /** 설정이 없으면 빈이 만들어지지 않을 수 있어 선택 주입한다. */
    private final org.springframework.beans.factory.ObjectProvider<JavaMailSender> senderProvider;

    /** 발송 결과 한 건. */
    public record MailResult(String to, boolean sent, String message) {
    }

    /** 지금 보낼 수 있는 상태인지. 화면이 버튼을 감출 때 쓴다. */
    public boolean usable() {
        return props.usable() && senderProvider.getIfAvailable() != null;
    }

    /**
     * 메일 한 통.
     *
     * @param to1 받는 사람(필수)
     * @param to2 받는 사람 2(선택 — 거래처 이메일2). 레거시도 둘까지만 받는다
     */
    public MailResult send(String to1, String to2, String subject, List<MailAttachment> attachments) {
        return send(to1, to2, subject, null, attachments, true);
    }

    /**
     * 본문을 직접 넣어 보내는 길 — <b>예약발송</b>이 쓴다.
     *
     * <p>★위 {@link #send(String, String, String, List)} 는 레거시를 그대로 옮긴 것이라
     * 본문이 설정값 하나로 고정돼 있다(거래명세서 메일은 늘 같은 문구다).
     * 예약발송은 담당자가 쓴 내용을 보내야 해서 본문을 받는 길을 따로 열었다.
     * <b>SMTP 를 다루는 곳은 여기 한 곳</b>이어야 하므로 새 서비스를 만들지 않고 여기에 더했다.
     *
     * @param body    본문. {@code null} 이면 설정값({@code daesung.mail.body})을 쓴다
     * @param ccSelf  발신 계정을 참조에 넣을지. ‼️예약발송은 <b>끈다</b> —
     *                수천 통을 보내면 발신 메일함이 사본으로 가득 찬다
     */
    public MailResult send(String to1, String to2, String subject, String body,
                           List<MailAttachment> attachments, boolean ccSelf) {
        return send(to1, to2, subject, body, attachments, ccSelf, null);
    }

    /**
     * ‼️<b>보내는 사람 주소를 지정해 보내는 길 — 예약발송이 쓴다.</b>
     *
     * <p>★왜 필요한가 — 지금까지 담당자 PC 가 직접 보낼 때는 <b>담당자가 화면에 적은
     * 주소가 그대로 「보낸 사람」</b>이었다. 서버가 보내게 되면서 설정값 하나로 고정하면
     * <b>받는 쪽에 보이는 주소가 달라지고, 답장이 담당자에게 가지 않는다.</b>
     * 그래서 화면에서 받은 주소를 그대로 「보낸 사람」으로 쓴다.
     *
     * <p>‼️그 주소로 보낼 수 있어야 한다(메일 서비스에 등록된 주소·도메인). 지금 설치본이
     * 그 주소로 보내 왔으므로 같은 계정이면 그대로 된다. 안 되면 실패 사유에 그대로 남는다.
     *
     * @param fromOverride 보낸 사람 주소. {@code null}·빈 값이면 설정값을 쓴다
     */
    public MailResult send(String to1, String to2, String subject, String body,
                           List<MailAttachment> attachments, boolean ccSelf, String fromOverride) {
        String primary = blankToNull(to1);
        if (primary == null) {
            // ★"이메일이 없다"는 실패와 다르다. 거래처 마스터에 주소가 안 채워진 것이고,
            //   담당자가 고칠 곳은 메일 설정이 아니라 거래처관리 화면이다.
            return new MailResult(null, false, "거래처에 등록된 이메일이 없습니다.");
        }
        if (!props.usable()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "메일 발송이 꺼져 있거나 발신 주소가 설정되지 않았습니다. "
                            + "서버 설정(daesung.mail.enabled·from)을 확인하세요.");
        }
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT,
                    "메일 서버가 설정되지 않았습니다(spring.mail.host).");
        }

        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from(fromOverride));
            helper.setTo(primary);
            String secondary = blankToNull(to2);
            if (secondary != null) {
                helper.setCc(secondary);
            }
            if (ccSelf && props.ccSender()) {
                // 레거시와 같다 — 보낸 기록이 발신 계정 메일함에 남는다.
                helper.addCc(props.from());
            }
            helper.setSubject(subject);
            String text = (body != null) ? body : (props.body() == null ? "" : props.body());
            helper.setText(text, false);

            for (MailAttachment a : attachments) {
                helper.addAttachment(a.filename(), new ByteArrayResource(a.content()));
            }
            sender.send(message);
            return new MailResult(primary, true, null);
        } catch (jakarta.mail.MessagingException | UnsupportedEncodingException
                 | org.springframework.mail.MailException e) {
            // ‼️한 건 실패로 일괄 발송 전체를 중단하지 않는다. 어느 거래처가 왜 실패했는지 남긴다.
            //   ★catch (Exception) 으로 묶지 않는다 — 정적분석이 잡기도 하지만,
            //     그러면 우리 코드의 NPE 같은 버그까지 "메일 실패"로 보고돼 원인이 묻힌다.
            //     받아야 할 것은 메일 계통 실패뿐이다(형식·인증·연결).
            return new MailResult(primary, false, e.getMessage());
        }
    }

    /**
     * 보낸 사람 주소. <b>지정된 값이 있으면 그것을 쓰고</b>, 없으면 설정값을 쓴다.
     *
     * <p>‼️지정된 주소를 쓸 때는 <b>표시 이름을 붙이지 않는다</b> — 설정값의 이름
     * (예: 회사명)을 남의 주소에 붙이면 받는 쪽에 <b>엉뚱한 이름으로</b> 보인다.
     */
    private InternetAddress from(String override)
            throws UnsupportedEncodingException, AddressException {
        String addr = (override == null || override.isBlank()) ? props.from() : override.trim();
        if (!addr.equals(props.from())) {
            return new InternetAddress(addr);
        }
        String name = (props.fromName() == null || props.fromName().isBlank())
                ? props.from() : props.fromName();
        return new InternetAddress(props.from(), name, StandardCharsets.UTF_8.name());
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    /** 첨부 하나짜리 편의 메서드. */
    public MailResult send(String to1, String to2, String subject, MailAttachment attachment) {
        List<MailAttachment> list = new ArrayList<>(1);
        list.add(attachment);
        return send(to1, to2, subject, list);
    }
}
