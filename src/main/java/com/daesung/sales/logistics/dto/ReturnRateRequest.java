package com.daesung.sales.logistics.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 회수단가(DTL_CD=0) 수정 요청. 근거: 레거시 물류비용등록.vb Button_RE_Modify(PAPER/OMR/ETC만). */
public record ReturnRateRequest(
        @Schema(description = "회수 시험지 단가", example = "30") @NotNull @PositiveOrZero Integer paper,
        @Schema(description = "회수 OMR 단가", example = "30") @NotNull @PositiveOrZero Integer omr,
        @Schema(description = "회수 단행본(ETC) 단가", example = "30") @NotNull @PositiveOrZero Integer etc,

        @Schema(description = """
                사유(**선택** — 발주처 2026-12-02 확정). 적어 두면 단가 수정 이력에 함께 남아
                「왜 이 값으로 바꿨나」를 뒤에서 되짚을 수 있다.""",
                example = "발주처 시험 수정값", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String reason
) {
}
