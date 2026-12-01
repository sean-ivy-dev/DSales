package com.daesung.sales.consignment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

/** 위탁 반품 되돌리기 결과. */
@Schema(description = "위탁 반품 되돌리기 결과")
public record ConsignReturnUndoResponse(

        @Schema(description = "되돌린 반품 전표번호", example = "CR-20261201-1") String returnNo,
        @Schema(description = "원 위탁출고 번호", example = "OUT-20261020-21") String sourceOutNo,
        @Schema(description = "반품 처리일(되돌린 반품의 날짜)") LocalDate processedDate,
        @Schema(description = "상품코드") String productCode,
        @Schema(description = "되돌린 수량(합)", example = "10") int returnQty,
        @Schema(description = "그중 미정산분", example = "10") int case2Qty,
        @Schema(description = "그중 확정매출분", example = "0") int case1Qty,

        @Schema(description = "되돌린 재고 이벤트 줄 수(보통 2 — 위탁창고·물류창고)", example = "2")
        int reversedTxnCount,

        @Schema(description = "되돌린 뒤 미결 총출고") int totalQty,
        @Schema(description = "되돌린 뒤 기정산") int settledQty,
        @Schema(description = "되돌린 뒤 반품 누적") int returnedQty,
        @Schema(description = "되돌린 뒤 미결 잔여") int remainingQty,

        @Schema(description = "되돌린 뒤 본사 물류창고 재고") int mainBalance,
        @Schema(description = "되돌린 뒤 위탁창고 재고") int consignBalance,

        @Schema(description = """
                ‼️**확정매출분(Case1)이 있던 반품**이면, 그때 만든 **매출 반품 행은 함께 지워지지 않는다**.
                매출 장부는 별도 경로(매출 취소)로 되돌려야 한다. 그 안내 문구가 여기 담긴다.""")
        String warning
) { }
