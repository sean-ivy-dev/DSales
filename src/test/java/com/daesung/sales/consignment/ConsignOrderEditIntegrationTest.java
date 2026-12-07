package com.daesung.sales.consignment;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.inventory.service.InventoryService;
import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 위탁출고 주문 수정·삭제(발송 전) — PM 2026-12-07 · 발주처 12/4 #97764.
 *
 * <p>위탁출고는 매출이 없어(정산 때 선다) 매출 수정 경로로 고칠 수 없었다. 화면은 「등록번호가
 * 없는 옛 주문이라 고칠 수 없다」고 안내했다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("위탁출고 주문 수정·삭제 — 발송 전 · 정산/반품 이력 없음 (PM 12/07)")
class ConsignOrderEditIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-CE" + (System.nanoTime() % 1_000_000L);

    @Autowired
    private InventoryService inventoryService;

    private Long partner;
    private Long main;
    private Long consign;
    private Long book;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients",
                Map.of("code", "CES" + SFX, "name", "인쇄", "type", "NORMAL"));
        partner = createId("/masters/clients",
                Map.of("code", "CEP" + SFX, "name", "위탁거래처", "type", "NORMAL"));
        main = createId("/masters/warehouses",
                Map.of("code", "CEM" + SFX, "name", "물류창고", "type", "MAIN"));
        consign = createId("/masters/warehouses", Map.of("code", "CEC" + SFX, "name", "위탁창고",
                "type", "CONSIGN", "ownerClientId", partner));
        Map<String, Object> b = new HashMap<>();
        b.put("code", "CEB" + SFX);
        b.put("name", "위탁수정도서");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("salesDivision", "교재");
        book = createId("/masters/products", b);
        post("/stock/inbound", Map.of("processedDate", "2049-01-05", "supplierClientId", sup,
                "destinationWarehouseId", main,
                "items", List.of(Map.of("productId", book, "unitCost", 1000, "qty", 900))));
    }

    private Map<String, Object> entry(String day, int qty, String type) {
        return Map.of("salesDate", day, "partnerId", partner, "warehouseId", main,
                "items", List.of(Map.of("productId", book, "shipmentType", type, "qty", qty,
                        "unitPrice", 10000, "supplyRate", 70)));
    }

    private String register(String day, int qty) {
        JsonNode r = post("/sales/entries", entry(day, qty, "CONSIGN_SHIP"));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
        JsonNode rows = data(get("/orders?fromDate=" + day + "&toDate=" + day + "&partnerId=" + partner))
                .path("content");
        assertThat(rows.size()).as("%s", rows).isEqualTo(1);
        assertThat(rows.get(0).path("consignment").asBoolean()).isTrue();
        return rows.get(0).path("orderNo").asText();
    }

    private int mainStock() {
        return inventoryService.balanceOf(book, main);
    }

    @Test
    @DisplayName("★발송 전 삭제 — 이고·미결·발송이 함께 사라지고 물류창고 재고가 돌아온다")
    void 삭제() {
        String day = "2049-04-01";
        int before = mainStock();
        String orderNo = register(day, 10);
        assertThat(mainStock()).isEqualTo(before - 10);

        JsonNode r = del("/consignment/orders", Map.of("orderNo", orderNo, "reason", "오입력"));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
        JsonNode d = data(r);
        assertThat(d.path("outNos")).hasSize(1);
        assertThat(d.path("qty").asInt()).isEqualTo(10);
        assertThat(d.path("shipmentDeleted").asBoolean()).isTrue();

        assertThat(mainStock()).as("재고 원복").isEqualTo(before);
        JsonNode rows = data(get("/orders?fromDate=" + day + "&toDate=" + day + "&partnerId=" + partner))
                .path("content");
        for (JsonNode row : rows) {
            assertThat(row.path("deleted").asBoolean()).as("남아 있다면 삭제 표시: %s", row).isTrue();
        }
        JsonNode pending = data(get("/consignment/pending?partnerId=" + partner)).path("items");
        for (JsonNode p : pending) {
            assertThat(p.path("sourceOutNo").asText()).isNotEqualTo(d.path("outNos").get(0).asText());
        }
    }

    @Test
    @DisplayName("★수정 = 지우고 다시 등록 — 수량 10 → 6, 재고는 6 만 빠진다")
    void 수정() {
        String day = "2049-04-02";
        int before = mainStock();
        String orderNo = register(day, 10);

        JsonNode r = put("/consignment/orders", Map.of("orderNo", orderNo, "reason", "수량 정정",
                "entry", entry(day, 6, "CONSIGN_SHIP")));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
        assertThat(data(r).path("items").get(0).path("salesNo").asText()).startsWith("OUT-");

        assertThat(mainStock()).isEqualTo(before - 6);
        JsonNode rows = data(get("/orders?fromDate=" + day + "&toDate=" + day + "&partnerId=" + partner))
                .path("content");
        long liveQty = 0;
        for (JsonNode row : rows) {
            if (!row.path("deleted").asBoolean()) {
                liveQty += row.path("totalQty").asLong();
            }
        }
        assertThat(liveQty).as("%s", rows).isEqualTo(6);
    }

    @Test
    @DisplayName("★상품준비중에서 수정 — 새 주문도 상품준비중으로 이어져 작업요청서에 남고, 재출력 안내가 붙는다")
    void 상품준비중_수정_단계유지() {
        String day = "2049-04-06";
        String orderNo = register(day, 8);
        handOverToLogistics(day, day, partner);

        JsonNode r = put("/consignment/orders", Map.of("orderNo", orderNo, "reason", "수량 정정",
                "entry", entry(day, 5, "CONSIGN_SHIP")));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
        boolean notice = false;
        for (JsonNode w : data(r).path("warnings")) {
            if ("REPRINT_WORK_ORDER".equals(w.path("code").asText())) {
                notice = w.path("message").asText().contains("작업요청서를 다시 출력");
            }
        }
        assertThat(notice).as("재출력 안내: %s", r).isTrue();

        JsonNode wo = data(get("/logistics/work-orders?fromDate=" + day + "&toDate=" + day
                + "&partnerId=" + partner)).path("content");
        long live = 0;
        for (JsonNode w : wo) {
            if (!w.path("deleted").asBoolean()) {
                assertThat(w.path("progressState").asText()).isEqualTo("PREPARING");
                live += w.path("totalQty").asLong();
            }
        }
        assertThat(live).as("물류가 새 수량을 본다: %s", wo).isEqualTo(5);
    }

    @Test
    @DisplayName("안내 문구 — 상품준비중 삭제는 있고, 접수완료 삭제는 없다")
    void 삭제_안내() {
        String d1 = "2049-04-07";
        String o1 = register(d1, 2);
        JsonNode a = data(del("/consignment/orders", Map.of("orderNo", o1, "reason", "x")));
        assertThat(a.path("previousState").asText()).isEqualTo("RECEIVED");
        assertThat(a.path("notice").isMissingNode() || a.path("notice").isNull()).as("%s", a).isTrue();

        String d2 = "2049-04-08";
        String o2 = register(d2, 2);
        handOverToLogistics(d2, d2, partner);
        JsonNode b = data(del("/consignment/orders", Map.of("orderNo", o2, "reason", "x")));
        assertThat(b.path("previousState").asText()).isEqualTo("PREPARING");
        assertThat(b.path("notice").asText()).contains("작업요청서를 다시 출력");
    }

    @Test
    @DisplayName("수정으로 일반 매출로 바꾸려 하면 거부 — 그 길은 삭제 후 매출등록")
    void 수정_일반매출_거부() {
        String day = "2049-04-03";
        String orderNo = register(day, 4);
        int before = mainStock();

        JsonNode r = put("/consignment/orders", Map.of("orderNo", orderNo, "reason", "바꾸기",
                "entry", entry(day, 4, "NORMAL_SHIP")));
        assertThat(r.path("success").asBoolean()).isFalse();
        assertThat(mainStock()).as("아무것도 안 바뀐다").isEqualTo(before);
    }

    @Test
    @DisplayName("★정산 이력이 있으면 거부한다")
    void 정산있으면_거부() {
        String day = "2049-04-04";
        String orderNo = register(day, 5);
        long coId = data(get("/consignment/pending?partnerId=" + partner)).path("items").findValues("consignmentOutId")
                .stream().mapToLong(JsonNode::asLong).max().orElseThrow();
        assertThat(post("/consignment/settle", Map.of("salesDate", day,
                "settlements", List.of(Map.of("consignmentOutId", coId, "settleQty", 1,
                        "unitPrice", 10000, "supplyRate", 70)))).path("success").asBoolean()).isTrue();

        JsonNode r = del("/consignment/orders", Map.of("orderNo", orderNo, "reason", "지우기"));
        assertThat(r.path("success").asBoolean()).isFalse();
        assertThat(r.path("error").path("message").asText()).contains("정산 또는 반품");
    }

    @Test
    @DisplayName("★발송준비중(작업요청서 출력 뒤)이면 거부한다 — 나간 뒤는 위탁 반품")
    void 발송준비중_거부() {
        String day = "2049-04-05";
        String orderNo = register(day, 3);
        handOverToLogistics(day, day, partner);
        long shipmentId = data(get("/logistics/work-orders?fromDate=" + day + "&toDate=" + day
                + "&partnerId=" + partner)).path("content").get(0).path("id").asLong();
        assertThat(post("/logistics/work-orders/" + shipmentId + "/print", null)
                .path("success").asBoolean()).isTrue();

        JsonNode r = del("/consignment/orders", Map.of("orderNo", orderNo, "reason", "지우기"));
        assertThat(r.path("success").asBoolean()).isFalse();
        assertThat(r.path("error").path("message").asText()).contains("발송준비중");
    }
}
