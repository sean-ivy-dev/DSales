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
                그 매출의 작업요청서까지 사라지면 안 된다.""") boolean shipmentDeleted,
        @Schema(description = "지우기 전 진행상태(RECEIVED 접수완료 / PREPARING 상품준비중)")
        String previousState,
        @Schema(description = """
                화면에 그대로 띄울 안내 — **상품준비중이었으면 값이 있다**(PM 2026-12-07).
                물류가 이미 작업요청서를 뽑았을 수 있어, 물류에 알려야 한다. 접수완료였으면 null.""")
        String notice
) {
    /** 상품준비중 건을 지우거나 고쳤을 때 띄우는 안내(PM 2026-12-07). */
    public static final String REPRINT_NOTICE =
            "물류가 이미 작업요청서를 출력했을 수 있습니다. 작업요청서를 다시 출력해 물류에 전달하세요.";
}
