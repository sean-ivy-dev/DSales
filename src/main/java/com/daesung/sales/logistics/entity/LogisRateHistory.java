package com.daesung.sales.logistics.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 물류비 단가 수정 이력 한 줄. 9번 ② — 발주처 2026-12-02 확정.
 *
 * <p>‼️<b>바뀌기 전 값이 어디에도 안 남았다.</b> 단가는 DSRE2 {@code tbl_logis_cost} 에
 * 제자리 UPDATE 되고 DSRE2 에는 이력 표가 없다. 우리 {@code logis_rate_override} 는
 * 「담당자가 직접 고친 행」 표시일 뿐 무엇을 얼마에서 얼마로 바꿨는지는 담지 않는다.
 * → 「단가 2줄(1006 · 3566)이 왜 달라졌나」를 되짚을 수가 없었다.
 *
 * <p>★<b>이력은 우리 매출 DB 에 남긴다</b> — DSRE2 는 사본 갱신으로 통째로 덮이므로
 * 거기에 남기면 갱신과 함께 사라진다. 그게 1006 · 3566 이 소리 없이 되돌아간 원인이다.
 *
 * <p>★<b>바뀐 칸만</b> 남긴다 — 일곱 칸을 매번 다 남기면 읽을 수 없다.
 */
@Entity
@Table(name = "logis_rate_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LogisRateHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** DSRE 시행코드. {@code 0}=회수단가. 우리 상품 단가만 바뀐 경우 null. */
    @Column(name = "dtl_cd")
    private Integer dtlCd;

    @Column(name = "product_id")
    private Long productId;

    /** 찍어 둔 상품코드 — 상품이 지워져도 이력은 읽혀야 한다. */
    @Column(name = "product_code", length = 50)
    private String productCode;

    @Column(name = "product_name", length = 200)
    private String productName;

    @Column(name = "field_code", nullable = false, length = 20)
    private String fieldCode;

    @Column(name = "field_name", nullable = false, length = 40)
    private String fieldName;

    /** 이전 값. {@code bSpare} 가 Y/N 이라 숫자도 문자로 담는다. */
    @Column(name = "old_value", length = 40)
    private String oldValue;

    @Column(name = "new_value", length = 40)
    private String newValue;

    @Column(name = "source", nullable = false, length = 20)
    private String source;

    /** 일괄 묶음 번호. 한 번에 수백 줄이 생겨 화면에서 접어 보이려면 필요하다. */
    @Column(name = "batch_no", length = 40)
    private String batchNo;

    @Column(name = "reason", length = 300)
    private String reason;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    @Column(name = "changed_by", length = 60)
    private String changedBy;

    public static LogisRateHistory of(Integer dtlCd, Long productId, String productCode,
                                      String productName, String fieldCode, String fieldName,
                                      String oldValue, String newValue, String source,
                                      String batchNo, String reason, String changedBy) {
        LogisRateHistory h = new LogisRateHistory();
        h.dtlCd = dtlCd;
        h.productId = productId;
        h.productCode = productCode;
        h.productName = productName;
        h.fieldCode = fieldCode;
        h.fieldName = fieldName;
        h.oldValue = oldValue;
        h.newValue = newValue;
        h.source = source;
        h.batchNo = batchNo;
        h.reason = reason;
        h.changedAt = LocalDateTime.now();
        h.changedBy = changedBy;
        return h;
    }
}
