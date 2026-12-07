package com.daesung.sales.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 재고현황 행 일괄 삭제 결과. */
@Schema(name = "PartnerProductStockDeleteResult", description = "재고현황 행 일괄 삭제 결과")
public record PartnerProductStockDeleteResult(

        @Schema(description = "요청 건수") int requested,

        @Schema(description = "실제로 지운 건수") int deleted,

        @Schema(description = """
                ‼️**원래 없던 건수**. 지울 것이 없어도 **오류가 아니다** —
                두 번 돌려도 같은 결과가 되게 한다(다시 돌릴 수 있어야 한다).""")
        int notFound,

        @Schema(description = "지우지 못한 건 — 거래처코드·도서코드·사유") List<Failure> failures,

        @Schema(description = """
                ‼️**지운 줄의 값**. 되돌려야 할 때 이 값으로 시딩하면 원래대로 돌아간다.
                지우기 전 숫자를 남기지 않으면 복구할 길이 없다.""")
        List<Removed> removed
) {

    /** 지우지 못한 한 건. */
    @Schema(name = "PartnerProductStockDeleteFailure")
    public record Failure(String partnerCode, String productCode, String reason) {
    }

    /** 지운 한 줄의 값(복구용). */
    @Schema(name = "PartnerProductStockRemoved")
    public record Removed(String partnerCode, String productCode,
                          int purchaseQty, int returnQty, int stockQty,
                          java.time.LocalDate stockUpdatedOn) {
    }
}
