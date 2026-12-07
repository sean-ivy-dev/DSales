package com.daesung.sales.consignment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 위탁출고 주문 삭제 요청(발송 전에만). */
public record ConsignOrderDeleteRequest(
        @Schema(description = "주문번호 — `GET /orders` 행의 `orderNo` 를 그대로(`consignment: true` 인 행)",
                example = "2026-12-04|123||교재", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank String orderNo,

        @Schema(description = "사유(이력에 남는다)", example = "수량 오입력", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 500) String reason
) {
}
