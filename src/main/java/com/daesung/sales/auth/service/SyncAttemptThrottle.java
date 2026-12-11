package com.daesung.sales.auth.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * 비밀번호 맞추기를 <b>잠그지 않고 늦춘다</b>.
 *
 * <p>‼️<b>왜 잠그지 않나</b> — 연구소는 아이디 하나를 여러 분이 함께 쓴다.
 * 잠그면 <b>한 분이 몇 번 틀린 것으로 연구소 전체 발송이 멈춘다</b>(PM 지적 2026-12-09).
 *
 * <p>★그래서 틀릴수록 <b>다음 시도까지 기다리게</b> 한다. 찍어서 맞히는 것은 막히고,
 * <b>아무도 잠기지 않는다.</b> 맞으면 기다림이 바로 풀린다.
 *
 * <p>‼️이 지연은 <b>이 길에만</b> 건다. 평소 로그인에 걸면 여러 PC 가 같은 아이디로
 * 로그인할 때 서로 느려진다.
 */
@Component
public class SyncAttemptThrottle {

    /** 아이디별 연속 실패 횟수. 맞으면 지운다. */
    private final Map<String, AtomicInteger> fails = new ConcurrentHashMap<>();

    /**
     * 기다릴 시간(밀리초). 3번째부터 2초 · 5번째부터 5초 · 그 뒤 10초.
     *
     * <p>★첫 두 번은 안 기다린다 — 사람이 흔히 한 번 틀린다.
     */
    public long waitMillisFor(String username) {
        int n = count(username);
        if (n < 2) {
            return 0L;
        }
        if (n < 4) {
            return 2_000L;
        }
        return (n < 6) ? 5_000L : 10_000L;
    }

    /** 틀렸다. */
    public void fail(String username) {
        fails.computeIfAbsent(key(username), k -> new AtomicInteger()).incrementAndGet();
    }

    /** 맞았다 — 기다림을 바로 푼다. */
    public void success(String username) {
        fails.remove(key(username));
    }

    private int count(String username) {
        AtomicInteger n = fails.get(key(username));
        return (n == null) ? 0 : n.get();
    }

    private static String key(String username) {
        return (username == null) ? "" : username.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
