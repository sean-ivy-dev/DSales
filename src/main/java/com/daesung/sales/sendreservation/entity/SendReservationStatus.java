package com.daesung.sales.sendreservation.entity;

/**
 * 예약 건의 상태.
 *
 * <p>‼️{@link #SENDING} 은 <b>두 서버가 같은 건을 집지 않게</b> 하는 자물쇠다.
 * 발송기가 {@code PENDING → SENDING} 을 <b>조건부 UPDATE</b> 로 바꾸고,
 * 바뀐 행이 1인 쪽만 가져간다(재고 잔량과 같은 방식 — read-modify-write 를 쓰지 않는다).
 */
public enum SendReservationStatus {

    /** 대기 — 아직 시각이 안 됐거나 집어 가기 전. 이때만 수정·취소가 된다. */
    PENDING("대기"),

    /** 발송중 — 어느 서버가 집어 갔다. */
    SENDING("발송중"),

    /** 완료 — 수신처를 다 돌았다(일부 실패가 있어도 완료다. 건별 사유는 수신처에 남는다). */
    DONE("완료"),

    /** 실패 — 준비 단계에서 통째로 못 보냈다(설정 없음·첨부 없음 등). */
    FAILED("실패"),

    /** 취소 — 담당자가 보내기 전에 거뒀다. */
    CANCELED("취소");

    private final String label;

    SendReservationStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 아직 안 나간 건인가 — 수정·취소가 되는 상태. */
    public boolean editable() {
        return this == PENDING;
    }
}
