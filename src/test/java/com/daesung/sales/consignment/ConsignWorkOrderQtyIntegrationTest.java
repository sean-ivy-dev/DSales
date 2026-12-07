package com.daesung.sales.consignment;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * 작업요청서의 위탁출고 수량 — PM 2026-12-07 (가)안.
 *
 * <p>"발송 전이면 반품분을 빼고, 발송완료면 원출고 그대로."
 *
 * <p>‼️예전엔 늘 원출고만 썼다. 그래서 상품준비중(작업요청서에 이미 보임)에서 위탁 반품으로
 * 되돌려도 수량이 그대로 남아 <b>물류가 원래 수량을 그대로 쌀 수 있었다</b>
 * (프론트 지적 12/7 — 발주처 #97764 를 되돌리려던 방법이 그 위험에 걸렸다).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("작업요청서 위탁출고 수량 — 발송 전 반품분 뺌 / 발송완료 원출고 (PM 12/07 (가)안)")
class ConsignWorkOrderQtyIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-WQ" + (System.nanoTime() % 1_000_000L);

    private Long partner;
    private Long main;
    private Long consign;
    private Long book;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients",
                Map.of("code", "WQS" + SFX, "name", "인쇄", "type", "NORMAL"));
        partner = createId("/masters/clients",
                Map.of("code", "WQP" + SFX, "name", "위탁거래처", "type", "NORMAL"));
        main = createId("/masters/warehouses",
                Map.of("code", "WQM" + SFX, "name", "물류창고", "type", "MAIN"));
        consign = createId("/masters/warehouses", Map.of("code", "WQC" + SFX, "name", "위탁창고",
                "type", "CONSIGN", "ownerClientId", partner));
        Map<String, Object> b = new HashMap<>();
        b.put("code", "WQB" + SFX);
        b.put("name", "위탁수량도서");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("salesDivision", "교재");
        book = createId("/masters/products", b);
        post("/stock/inbound", Map.of("processedDate", "2049-01-05", "supplierClientId", sup,
                "destinationWarehouseId", main,
                "items", List.of(Map.of("productId", book, "unitCost", 1000, "qty", 900))));
    }

    private long consignOut(String day, int qty) {
        JsonNode out = data(post("/consignment/out", Map.of(
                "processedDate", day, "partnerId", partner,
                "fromWarehouseId", main, "toWarehouseId", consign,
                "items", List.of(Map.of("productId", book, "qty", qty)))));
        return out.path("items").get(0).path("consignmentOutId").asLong();
    }

    private void returnQty(String day, long coId, int qty) {
        JsonNode r = post("/consignment/return", Map.of("processedDate", day,
                "items", List.of(Map.of("consignmentOutId", coId, "returnQty", qty))));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
    }

    private JsonNode workOrder(String day) {
        JsonNode content = data(get("/logistics/work-orders?fromDate=" + day + "&toDate=" + day
                + "&partnerId=" + partner)).path("content");
        assertThat(content.size()).as("%s", content).isEqualTo(1);
        return content.get(0);
    }

    private long consignQty(JsonNode wo) {
        long q = 0;
        for (JsonNode l : wo.path("lines")) {
            if (l.path("consignment").asBoolean()) {
                q += l.path("qty").asLong();
            }
        }
        return q;
    }

    @Test
    @DisplayName("★발송 전(상품준비중)에 반품하면 작업요청서 수량이 줄어든다 — 10 − 4 = 6")
    void 발송전_반품분_뺌() {
        String day = "2049-02-03";
        long co = consignOut(day, 10);
        handOverToLogistics(day, day, partner);
        assertThat(consignQty(workOrder(day))).isEqualTo(10);

        returnQty(day, co, 4);

        JsonNode wo = workOrder(day);
        assertThat(consignQty(wo)).as("물류가 쌀 수량: %s", wo).isEqualTo(6);
        assertThat(wo.path("totalQty").asLong()).as("합계도 함께").isEqualTo(6);
    }

    @Test
    @DisplayName("발송 전에 전량 반품하면 그 줄이 빠진다 — 「0개를 싸라」는 지시를 내지 않는다")
    void 발송전_전량반품_줄없음() {
        String day = "2049-02-04";
        long co = consignOut(day, 5);
        handOverToLogistics(day, day, partner);

        returnQty(day, co, 5);

        JsonNode wo = workOrder(day);
        assertThat(consignQty(wo)).isZero();
        boolean anyConsign = false;
        for (JsonNode l : wo.path("lines")) {
            anyConsign |= l.path("consignment").asBoolean();
        }
        assertThat(anyConsign).as("위탁 줄이 남지 않는다: %s", wo).isFalse();
    }

    @Test
    @DisplayName("★발송완료 뒤 반품해도 작업요청서는 원출고 그대로 — 이미 나간 상자는 그대로다")
    void 발송완료_원출고_유지() {
        String day = "2049-02-05";
        long co = consignOut(day, 8);
        handOverToLogistics(day, day, partner);
        long shipmentId = workOrder(day).path("id").asLong();
        assertThat(put("/logistics/work-orders/" + shipmentId + "/shipping",
                Map.of("boxCount", 1, "sentDate", day)).path("success").asBoolean()).isTrue();
        assertThat(workOrder(day).path("progressState").asText()).isEqualTo("SHIPPED");

        returnQty(day, co, 3);

        assertThat(consignQty(workOrder(day))).as("발송완료는 원출고").isEqualTo(8);
    }
}
