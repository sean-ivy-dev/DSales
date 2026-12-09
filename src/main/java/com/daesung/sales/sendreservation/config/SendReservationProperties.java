package com.daesung.sales.sendreservation.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 예약발송 설정. <b>운영과 시험이 이 값들로만 갈린다</b> — 같은 배포가 두 서버에 올라가기 때문이다.
 *
 * <p>‼️<b>허용 목록이 비면 「전부 차단」이다.</b> 비었을 때 전부 허용으로 두면
 * 시험 서버에 설정을 빠뜨리는 순간 <b>실제 학원·학교로 나간다.</b>
 * 운영에서만 {@code unrestricted} 를 <b>명시적으로</b> 켠다 —
 * 실수하면 "안 나가는 쪽"으로 틀어지지, 나가는 쪽으로 틀어지지 않는다.
 *
 * @param enabled       예약발송 전체 스위치. ‼️<b>기본 꺼짐</b> — 설정이 빈 채로 켜 두면
 *                      조용히 실패하는데 담당자는 보냈다고 믿는다. 값이 다 들어간 뒤에 켠다
 * @param unrestricted  제한 없이 보낼지. <b>운영에서만 true</b>
 * @param allowedEmails 허용 메일 주소·도메인(소문자). {@code @daesung.co.kr} 처럼 도메인도 됨
 * @param allowedPhones 허용 전화번호(숫자만)
 * @param subjectPrefix 제목 앞에 붙일 말. 시험은 {@code [시험]}
 * @param smsTestMode   알리고 시험모드. ‼️켜면 <b>실제 문자가 나가지 않고 과금도 없다</b> —
 *                      허용 목록과 <b>이중으로</b> 막는다. 시험 서버에서 켠다
 * @param attachmentMaxMb 첨부 하나의 크기 상한(MB)
 * @param attachmentKeepDays ‼️보낸 뒤 며칠 지나면 <b>내용만 비울지</b>(줄은 남긴다)
 * @param emailPerSecond ‼️메일을 <b>초당 몇 건</b>까지 보낼지. 넘기면 받는 쪽이 거부해
 *                       「실패」로 쌓인다(DSRE2 는 10으로 두고 있었다). 0 이하면 제한 없음
 * @param smsPerSecond   문자를 초당 몇 건까지. ‼️알리고 제한은 <b>업체 확인 중</b>이라
 *                       보수적으로 잡아 둔다 — 모르는 채 빠르게 보내다 거부당하는 것보다 낫다
 * @param sendMaxRetry   「너무 빠르다」고 거부당했을 때 다시 보낼 횟수
 * @param batchSize     한 번에 집어 갈 예약 건 수
 * @param stuckMinutes  「발송중」인 채로 몇 분이 지나면 되돌릴지(서버가 죽은 경우)
 */
@ConfigurationProperties(prefix = "daesung.send-reservation")
public record SendReservationProperties(
        boolean enabled,
        boolean unrestricted,
        List<String> allowedEmails,
        List<String> allowedPhones,
        String subjectPrefix,
        boolean smsTestMode,
        Integer attachmentMaxMb,
        Integer attachmentKeepDays,
        Integer emailPerSecond,
        Integer smsPerSecond,
        Integer sendMaxRetry,
        Integer batchSize,
        Integer stuckMinutes
) {

    public SendReservationProperties {
        allowedEmails = allowedEmails == null ? List.of() : allowedEmails;
        allowedPhones = allowedPhones == null ? List.of() : allowedPhones;
        subjectPrefix = subjectPrefix == null ? "" : subjectPrefix;
        attachmentMaxMb = attachmentMaxMb == null ? Integer.valueOf(20) : attachmentMaxMb;
        attachmentKeepDays = attachmentKeepDays == null ? Integer.valueOf(30) : attachmentKeepDays;
        emailPerSecond = emailPerSecond == null ? Integer.valueOf(10) : emailPerSecond;
        smsPerSecond = smsPerSecond == null ? Integer.valueOf(5) : smsPerSecond;
        sendMaxRetry = sendMaxRetry == null ? Integer.valueOf(5) : sendMaxRetry;
        batchSize = batchSize == null ? Integer.valueOf(20) : batchSize;
        stuckMinutes = stuckMinutes == null ? Integer.valueOf(30) : stuckMinutes;
    }

    /**
     * 이 수신처로 보내도 되나.
     *
     * <p>‼️{@code unrestricted} 가 꺼져 있고 허용 목록이 비어 있으면 <b>아무 데도 못 보낸다.</b>
     * 그게 안전한 쪽이다.
     */
    public boolean allowed(String recipient, boolean email) {
        if (unrestricted) {
            return true;
        }
        if (recipient == null || recipient.isBlank()) {
            return false;
        }
        // ‼️대소문자 변환을 쓰지 않는다 — 터키어 i 처럼 로케일에 따라 글자가 달라지는 변환이라
        //   정적분석도 잡는다. 허용 목록은 운영이 직접 넣는 고정값이므로 **정확 비교**로 충분하다.
        //   (메일 주소는 대소문자를 가리지 않으므로 ASCII 범위만 손으로 낮춘다)
        String v = asciiLower(recipient.trim());
        List<String> list = email ? allowedEmails : allowedPhones;
        for (String raw : list) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String a = asciiLower(raw.trim());
            if (email) {
                // 도메인만 적어 두면 그 도메인 전부를 허용한다(@daesung.co.kr).
                if (a.startsWith("@") ? v.endsWith(a) : v.equals(a)) {
                    return true;
                }
            } else if (digits(v).equals(digits(a))) {
                return true;
            }
        }
        return false;
    }

    /** ASCII 범위만 소문자로. 로케일에 흔들리지 않는다. */
    private static String asciiLower(String s) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= 'A' && c[i] <= 'Z') {
                c[i] = (char) (c[i] + 32);
            }
        }
        return new String(c);
    }

    /** 번호는 하이픈이 섞이므로 숫자만 뽑아 비교한다. */
    public static String digits(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }
}
