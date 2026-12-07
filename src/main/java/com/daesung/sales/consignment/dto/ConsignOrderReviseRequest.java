package com.daesung.sales.consignment.dto;

import com.daesung.sales.sale.dto.SalesEntryRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 위탁출고 주문 수정 요청 = 지우고 다시 등록(한 트랜잭션). */
public record ConsignOrderReviseRequest(
        @Schema(description = "고칠 주문번호 — `GET /orders` 행의 `orderNo`",
                example = "2026-12-04|123||교재", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank String orderNo,

        @Schema(description = "사유(이력에 남는다)", example = "수량 정정", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 500) String reason,

        @Schema(description = """
                새로 등록할 내용 — **`POST /sales/entries` 와 같은 본문**이다.
                ‼️품목은 전부 `CONSIGN_SHIP` 이어야 한다(위탁출고를 일반 매출로 바꾸는 길이 아니다).""",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull @Valid SalesEntryRequest entry
) {
}
