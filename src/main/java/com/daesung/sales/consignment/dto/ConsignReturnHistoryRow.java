package com.daesung.sales.consignment.dto;

import com.daesung.sales.consignment.entity.ConsignmentReturn;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 위탁 반품 이력 한 줄 — 화면이 [되돌리기] 버튼을 붙이는 목록. */
@Schema(description = "위탁 반품 이력")
public record ConsignReturnHistoryRow(
        @Schema(description = "반품 전표번호", example = "CR-20261201-1") String returnNo,
        @Schema(description = "반품 처리일") LocalDate processedDate,
        @Schema(description = "반품 수량(합)") int returnQty,
        @Schema(description = "미정산분(재고가 위탁→물류로 돌아간 수량)") int case2Qty,
        @Schema(description = "확정매출분(매출 반품 행을 만든 수량)") int case1Qty,
        @Schema(description = "메모") String memo,
        @Schema(description = "등록자") String createdBy,
        @Schema(description = "등록 시각") LocalDateTime createdAt,
        @Schema(description = "**되돌렸는가**. true 면 [되돌리기] 버튼을 잠근다") boolean canceled,
        @Schema(description = "되돌린 시각") LocalDateTime canceledAt,
        @Schema(description = "되돌린 사람") String canceledBy,
        @Schema(description = "되돌린 사유") String cancelReason
) {
    public static ConsignReturnHistoryRow from(ConsignmentReturn r) {
        return new ConsignReturnHistoryRow(
                r.getReturnNo(), r.getProcessedDate(), r.getReturnQty(),
                r.getCase2Qty(), r.getCase1Qty(), r.getMemo(),
                r.getCreatedBy(), r.getCreatedAt(),
                r.isCanceled(), r.getCanceledAt(), r.getCanceledBy(), r.getCancelReason());
    }
}
