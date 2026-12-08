package com.daesung.sales.sendreservation.entity;

/**
 * 수신처 한 줄의 상태.
 *
 * <p>‼️{@link #BLOCKED} 와 {@link #SKIPPED} 를 <b>조용히 삼키지 않는다</b> —
 * 안 보냈는데 「완료」로만 보이면 담당자는 보냈다고 믿는다. 사유까지 함께 남긴다.
 */
public enum SendTargetStatus {

    /** 대기. */
    PENDING("대기"),

    /** 보냈다. */
    SENT("발송"),

    /** 못 보냈다 — 사유는 {@code failReason} 에 남는다. */
    FAILED("실패"),

    /**
     * ‼️시험 서버에서 막혔다 — 허용 수신처 밖이다.
     * 운영에서는 나오지 않는다.
     */
    BLOCKED("시험 서버 차단"),

    /** 형식이 아니거나(이메일 모양이 아님) 같은 수신처가 겹쳐 건너뛰었다. */
    SKIPPED("건너뜀");

    private final String label;

    SendTargetStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
