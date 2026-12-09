package com.daesung.sales.sendreservation.service;

import com.daesung.sales.sendreservation.config.SendReservationProperties;
import java.util.EnumMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 보내는 속도를 늦춘다 — <b>받는 쪽 초당 제한을 넘기지 않게</b>.
 *
 * <p>‼️<b>없으면 많이 보낼 때 중간부터 거부당해 「실패」로 쌓인다.</b>
 * DSRE2 는 메일을 <b>초당 10건까지</b>만 보내고 걸리면 잠깐 쉬었다 다시 보냈는데,
 * 서버로 옮기면서 그 처리를 가져오지 않았다(PM 지적 2026-12-09).
 *
 * <p>★<b>한 건씩 차례로 보내는 구조</b>라 간격만 지키면 된다.
 * 여러 담당자가 같은 시각에 걸어도 서버가 하나씩 처리하므로 합쳐서 제한을 넘지 않는다.
 *
 * <p>‼️문자(알리고) 쪽 제한은 <b>업체에 확인 중</b>이다. 확인 전까지는 설정값으로 두고
 * 보수적으로(느리게) 잡는다 — 모르는 채 빠르게 보내다 거부당하는 것보다 낫다.
 */
@Component
@RequiredArgsConstructor
public class SendRateLimiter {

    private final SendReservationProperties properties;

    /** 수단별 마지막 발송 시각(밀리초). 한 서버 안에서만 쓴다. */
    private final Map<Kind, Long> lastSentAt = new EnumMap<>(Kind.class);

    public enum Kind {
        /** 이메일 — SES. */
        EMAIL,
        /** 문자 — 알리고. */
        SMS
    }

    /**
     * 보내기 직전에 부른다. 앞 건과의 간격이 모자라면 <b>그만큼 기다린다</b>.
     *
     * <p>★{@code synchronized} 로 둔다 — 지금은 한 스레드지만, 나중에 여럿이 되면
     * 간격이 깨져 제한을 넘는다. 그때 가서 찾기 어려운 종류의 버그다.
     */
    public synchronized void acquire(Kind kind) {
        int perSecond = (kind == Kind.EMAIL)
                ? properties.emailPerSecond() : properties.smsPerSecond();
        if (perSecond <= 0) {
            return;     // 0 이하면 제한하지 않는다(시험용).
        }
        long gap = 1000L / perSecond;
        long now = System.currentTimeMillis();
        Long last = lastSentAt.get(kind);

        if (last != null) {
            long wait = last + gap - now;
            if (wait > 0) {
                sleep(wait);
                now = System.currentTimeMillis();
            }
        }
        lastSentAt.put(kind, now);
    }

    /**
     * 받는 쪽이 「너무 빠르다」고 거부했을 때 — 조금 쉬었다 다시 보낸다.
     *
     * @param attempt 몇 번째 재시도인지(0부터). 갈수록 더 오래 쉰다
     */
    public void backoff(int attempt) {
        sleep(Math.min(500L * (1L << Math.min(attempt, 4)), 8000L));
    }

    /**
     * 받는 쪽이 준 사유가 <b>속도 때문</b>인지. 그때만 다시 보낸다 —
     * 주소가 틀린 것 같은 사유로 다시 보내면 같은 실패를 반복할 뿐이다.
     */
    public static boolean looksThrottled(String message) {
        if (message == null) {
            return false;
        }
        String m = message.toLowerCase(java.util.Locale.ROOT);
        return m.contains("throttl") || m.contains("rate exceeded")
                || m.contains("maximum sending rate") || m.contains("too many")
                || m.contains("try again later") || m.contains("454");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            // ‼️깃발을 되살린다 — 삼키면 위에서 "멈추라"는 신호를 못 받는다.
            Thread.currentThread().interrupt();
        }
    }
}
