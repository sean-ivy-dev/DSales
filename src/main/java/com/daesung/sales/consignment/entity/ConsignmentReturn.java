package com.daesung.sales.consignment.entity;

import com.daesung.sales.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 위탁 반품 이력 — <b>반품 한 번이 한 행</b>(발주처 2026-12-01).
 *
 * <p>‼️<b>왜 만들었나.</b> 전까지 위탁 반품은 미결 원장에 <b>수량만 누적</b>됐다
 * ({@code consignment_out.returned_qty}). 그래서 두 가지를 못 했다.
 * <ul>
 *   <li><b>출고/반품 조회에 「반품 줄」로 못 보인다</b> — 반품한 날짜가 어디에도 없었다.</li>
 *   <li><b>되돌릴 수 없다</b> — 무엇을 얼마나 넣었는지 기록이 없었다.</li>
 * </ul>
 * 재고 이벤트는 2줄 남지만 <b>전표번호가 없어</b> 어느 미결의 반품인지 특정할 수 없었다.
 *
 * <p>★<b>전표번호 {@code CR-yyyyMMdd-n} 이 열쇠다.</b> 같은 번호를 재고 이벤트에도 찍어,
 * 그 번호 하나로 <b>조회 표시와 되돌리기가 모두</b> 된다.
 *
 * <p>★<b>되돌려도 행은 남는다</b>({@code canceled} 표시만). 지운 기록이 사라지면
 * 「왜 재고가 움직였다 돌아왔나」를 설명할 수 없다.
 */
@Entity
@Table(name = "consignment_return")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsignmentReturn extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 반품 전표번호 {@code CR-yyyyMMdd-n}. 재고 이벤트에도 같은 번호가 찍힌다. */
    @Column(name = "return_no", nullable = false, length = 30, updatable = false)
    private String returnNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "consignment_out_id", nullable = false)
    private ConsignmentOut consignmentOut;

    /** 반품 처리일 — <b>출고/반품 조회의 거래일자가 이 값</b>이다(원 출고일이 아니다). */
    @Column(name = "processed_date", nullable = false)
    private LocalDate processedDate;

    @Column(name = "return_qty", nullable = false)
    private int returnQty;

    /** 미정산분 반품 — <b>위탁창고 → 물류창고</b> 재고가 움직인다. */
    @Column(name = "case2_qty", nullable = false)
    private int case2Qty;

    /** 확정매출분 반품 — <b>매출 반품 행</b>을 만든다. 재고는 Case2 와 같은 방향으로 움직인다. */
    @Column(name = "case1_qty", nullable = false)
    private int case1Qty;

    @Column(nullable = false)
    private boolean canceled;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    @Column(name = "canceled_by", length = 50)
    private String canceledBy;

    @Column(name = "cancel_reason", length = 255)
    private String cancelReason;

    @Column(length = 255)
    private String memo;

    public static ConsignmentReturn of(String returnNo, ConsignmentOut out, LocalDate processedDate,
                                       int case2Qty, int case1Qty, String memo) {
        ConsignmentReturn r = new ConsignmentReturn();
        r.returnNo = returnNo;
        r.consignmentOut = out;
        r.processedDate = processedDate;
        r.case2Qty = case2Qty;
        r.case1Qty = case1Qty;
        r.returnQty = case2Qty + case1Qty;
        r.memo = memo;
        return r;
    }

    /** 되돌렸음을 표시한다. <b>행은 지우지 않는다</b> — 되돌린 사실도 기록이다. */
    public void markCanceled(String by, String reason) {
        this.canceled = true;
        this.canceledAt = LocalDateTime.now();
        this.canceledBy = by;
        this.cancelReason = reason;
    }
}
