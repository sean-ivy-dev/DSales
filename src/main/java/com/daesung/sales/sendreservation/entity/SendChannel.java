package com.daesung.sales.sendreservation.entity;

/**
 * 예약발송 수단. <b>둘 다 이미 쓰고 있는 길</b>이라 새로 만들지 않았다 —
 * 예약발송이 새로 만드는 것은 "PC 가 꺼져 있어도 보낸다" 하나뿐이다.
 */
public enum SendChannel {

    /** 이메일 — AWS SES(SMTP). 첨부 여러 개. */
    EMAIL("이메일"),

    /**
     * 문자 — 알리고.
     * ‼️첨부는 <b>이미지 1개</b>만 나간다. 본문은 1000자(2000byte) 상한이다.
     */
    SMS("문자");

    private final String label;

    SendChannel(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
