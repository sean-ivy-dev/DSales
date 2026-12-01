package com.daesung.sales.product.dto;

import com.daesung.sales.product.entity.PartnerProductStock;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** [관리자] 특약점 재고현황에 저장된 한 행 — 시작값 적재 전·후 대조용. */
@Schema(description = "특약점 재고현황 저장 행(관리자)")
public record PartnerProductStockAdminRow(

        @Schema(description = "거래처코드", example = "A10A151") String partnerCode,
        @Schema(description = "거래처명") String partnerName,
        @Schema(description = "도서코드", example = "DL-H2025A01-01") String productCode,
        @Schema(description = "도서명") String productName,

        @Schema(description = "매입(누적)", example = "30") int purchaseQty,
        @Schema(description = "반품(누적)", example = "2") int returnQty,
        @Schema(description = "재고", example = "28") int stockQty,

        @Schema(description = """
                특약점이 **재고를 마지막으로 넣은 날**. 비어 있으면 특약점이 손대지 않은 행이다
                (= 이관·시딩으로만 생긴 행).""")
        LocalDate stockUpdatedOn,

        @Schema(description = "행이 만들어진 때") LocalDateTime createdAt,
        @Schema(description = "마지막으로 바뀐 때") LocalDateTime updatedAt,
        @Schema(description = "마지막으로 바꾼 사람") String updatedBy
) {
    public static PartnerProductStockAdminRow from(PartnerProductStock s) {
        return new PartnerProductStockAdminRow(
                s.getPartner().getCode(), s.getPartner().getName(),
                s.getProduct().getCode(), s.getProduct().getName(),
                s.getPurchaseQty(), s.getReturnQty(), s.getStockQty(),
                s.getStockUpdatedOn(),
                s.getCreatedAt(), s.getUpdatedAt(), s.getUpdatedBy());
    }
}
