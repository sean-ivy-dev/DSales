package com.daesung.sales.consignment.dto;

import com.daesung.sales.consignment.entity.ConsignmentReturn;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 위탁 반품 이력 한 줄 — 화면이 [되돌리기] 버튼을 붙이는 목록. */
@Schema(description = "위탁 반품 이력")
public record ConsignReturnHistoryRow(
        @Schema(description = "반품 전표번호", example = "CR-20261201-1") String returnNo,

        @Schema(description = """
                ‼️**원 위탁출고번호**(OUT-). 거래처·기간으로 보는 목록에서는 여러 출고가 섞이는데
                이 칸이 없어 **어느 출고의 반품인지 알 수 없었다**(PM 2026-12-02 ②).
                역추적의 키다.""", example = "OUT-20261101-12")
        String sourceOutNo,

        @Schema(description = "원 위탁출고 id — [되돌리기]·상세로 넘어가는 키") Long consignmentOutId,

        @Schema(description = "도서코드. **무엇을 반품했나** — 목록에 이 칸이 없었다") String productCode,

        @Schema(description = "도서명") String productName,

        @Schema(description = "거래처코드") String partnerCode,

        @Schema(description = "거래처명") String partnerName,

        @Schema(description = "학교코드(원 출고에 담긴 값)") String schoolCode,

        @Schema(description = "학교명") String schoolName,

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
        var out = r.getConsignmentOut();
        var product = (out == null) ? null : out.getProduct();
        var partner = (out == null) ? null : out.getPartner();
        return new ConsignReturnHistoryRow(
                r.getReturnNo(),
                (out == null) ? null : out.getSourceOutNo(),
                (out == null) ? null : out.getId(),
                (product == null) ? null : product.getCode(),
                (product == null) ? null : product.getName(),
                (partner == null) ? null : partner.getCode(),
                (partner == null) ? null : partner.getName(),
                (out == null) ? null : out.getSchoolCode(),
                (out == null) ? null : out.getSchoolName(),
                r.getProcessedDate(), r.getReturnQty(),
                r.getCase2Qty(), r.getCase1Qty(), r.getMemo(),
                r.getCreatedBy(), r.getCreatedAt(),
                r.isCanceled(), r.getCanceledAt(), r.getCanceledBy(), r.getCancelReason());
    }
}
