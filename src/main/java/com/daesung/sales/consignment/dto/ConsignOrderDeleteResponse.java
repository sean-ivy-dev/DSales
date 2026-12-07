package com.daesung.sales.consignment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 위탁출고 주문 삭제 결과. */
public record ConsignOrderDeleteResponse(
        @Schema(description = "지운 주문번호") String orderNo,
        @Schema(description = "지운 위탁출고번호(OUT-) — 이고·미결이 함께 지워졌다") List<String> outNos,
        @Schema(description = "물류창고로 돌아간 수량 합") int qty,
        @Schema(description = """
                발송 건(작업요청서)도 지웠는가. 같은 키에 이관 매출이 남아 있으면 false —
                그 매출의 작업요청서까지 사라지면 안 된다.""") boolean shipmentDeleted
) {
}
