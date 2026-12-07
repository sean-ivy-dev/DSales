package com.daesung.sales.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 특약점 재고현황 행 <b>일괄 삭제</b>(관리자 전용). PM 확정 2026-12-07 (가)안.
 *
 * <p>‼️<b>왜 필요한가</b> — 시딩({@code seed-baseline})은 <b>덮어쓰기만</b> 한다.
 * 이관으로 들어온 93행 중 <b>거래 안 하는 곳 · 폐기 예정 도서 11행을 빼야</b> 하는데
 * 지우는 길이 없었다. 수량을 0 으로 덮으면 줄이 남아 화면에 계속 보인다.
 *
 * <p>★<b>실제로 지운다</b>(하드 삭제) — 재고현황은 거래처가 직접 적는 숫자이고
 * 되돌릴 일이 생기면 시딩으로 다시 넣으면 된다. 논리삭제를 두면 그 행이 다시 올라올 때
 * 「살아 있는 행이 둘」이 되는 길이 생긴다.
 */
@Schema(name = "PartnerProductStockDeleteBulkRequest", description = "재고현황 행 일괄 삭제")
public record PartnerProductStockDeleteBulkRequest(

        @Schema(description = "지울 거래처×도서 목록", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty @Valid List<Item> items,

        @Schema(description = """
                사유. ‼️**적어 주십시오** — 무엇을 왜 지웠는지가 남지 않으면
                뒤에서 되짚을 수 없습니다(이력 표가 따로 없는 자료다).""",
                example = "12/1 대조표 확인분 — 거래 안 하는 곳 7행 · 폐기 예정 4행")
        String reason
) {

    /** 지울 한 줄. */
    @Schema(name = "PartnerProductStockDeleteItem")
    public record Item(
            @Schema(description = "거래처코드(우리 매출코드)", example = "A14D173",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank String partnerCode,

            @Schema(description = "도서코드", example = "DL-H2024A-01",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank String productCode
    ) {
    }
}
