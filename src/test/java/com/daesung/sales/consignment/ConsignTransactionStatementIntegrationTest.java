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
 * 거래명세서에 위탁출고 줄 — PM 2026-12-07 (한 표에 섞고 비고 「위탁출고」) · 프론트 02 §1.
 *
 * <p>‼️예전엔 거래명세서가 매출 줄만 읽어서 위탁출고만 한 주문은 품명·수량이 <b>빈칸</b>이었다
 * (발주처 12/4 ①, 마이맥북스 위탁출고 3줄).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("거래명세서 위탁출고 줄 — 미결 잔여만 · 금액 0 · 수량 합계에만 (PM 12/07)")
class ConsignTransactionStatementIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-TS" + (System.nanoTime() % 1_000_000L);
    private static final String FROM = "2049-03-01";
    private static final String TO = "2049-03-31";

    private Long partner;
    private Long main;
    private Long consign;
    private Long book;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients",
                Map.of("code", "TSS" + SFX, "name", "인쇄", "type", "NORMAL"));
        partner = createId("/masters/clients",
                Map.of("code", "TSP" + SFX, "name", "위탁거래처", "type", "NORMAL"));
        main = createId("/masters/warehouses",
                Map.of("code", "TSM" + SFX, "name", "물류창고", "type", "MAIN"));
        consign = createId("/masters/warehouses", Map.of("code", "TSC" + SFX, "name", "위탁창고",
                "type", "CONSIGN", "ownerClientId", partner));
        Map<String, Object> b = new HashMap<>();
        b.put("code", "TSB" + SFX);
        b.put("name", "위탁명세도서");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("salesDivision", "교재");
        book = createId("/masters/products", b);
        post("/stock/inbound", Map.of("processedDate", "2049-01-05", "supplierClientId", sup,
                "destinationWarehouseId", main,
                "items", List.of(Map.of("productId", book, "unitCost", 1000, "qty", 900))));

        // 위탁출고 10(학교 SCA) → 3 정산 → 미결 잔여 7
        JsonNode out = data(post("/consignment/out", Map.of(
                "processedDate", "2049-03-05", "partnerId", partner, "schoolCode", "SCA" + SFX,
                "fromWarehouseId", main, "toWarehouseId", consign,
                "items", List.of(Map.of("productId", book, "qty", 10)))));
        long coId = out.path("items").get(0).path("consignmentOutId").asLong();
        assertThat(post("/consignment/settle", Map.of("salesDate", "2049-03-20",
                "settlements", List.of(Map.of("consignmentOutId", coId, "settleQty", 3,
                        "unitPrice", 10000, "supplyRate", 70)))).path("success").asBoolean()).isTrue();

        // 다른 학교(SCB)로 위탁출고 4 — 학교별 명세서 분리 확인용
        post("/consignment/out", Map.of(
                "processedDate", "2049-03-06", "partnerId", partner, "schoolCode", "SCB" + SFX,
                "fromWarehouseId", main, "toWarehouseId", consign,
                "items", List.of(Map.of("productId", book, "qty", 4))));
    }

    private JsonNode statement(String extra) {
        return data(get("/sales/transaction-statement?partnerId=" + partner
                + "&fromDate=" + FROM + "&toDate=" + TO + extra));
    }

    @Test
    @DisplayName("★위탁 줄이 유가 표에 CONSIGN 으로 실린다 — 미결 잔여만(10−3=7), 정산분은 매출 줄로")
    void 위탁줄_미결잔여만() {
        JsonNode d = statement("");
        long consignQty = 0;
        long saleQty = 0;
        for (JsonNode l : d.path("pricedLines")) {
            if ("CONSIGN".equals(l.path("category").asText())) {
                consignQty += l.path("qty").asLong();
                assertThat(l.path("supplyAmount").asLong()).as("금액 0: %s", l).isZero();
                assertThat(l.path("unitSupplyPrice").asLong()).isZero();
                assertThat(l.path("listPrice").asInt()).as("정가는 싣는다").isEqualTo(10000);
                assertThat(l.path("supplyRate").asInt()).isEqualTo(70);
            } else {
                saleQty += l.path("qty").asLong();
            }
        }
        assertThat(consignQty).as("SCA 미결 7 + SCB 4: %s", d).isEqualTo(11);
        assertThat(saleQty).as("정산 3 은 매출 줄: %s", d).isEqualTo(3);

        JsonNode t = d.path("totals");
        assertThat(t.path("pricedQty").asLong()).as("수량엔 위탁 포함").isEqualTo(14);
        assertThat(t.path("supplyAmount").asLong()).as("금액엔 정산분만 21,000").isEqualTo(21000);
    }

    @Test
    @DisplayName("학교별 명세서도 같은 규칙 — 위탁만 있는 학교도 발행 대상에 나온다")
    void 학교별() {
        JsonNode a = statement("&schoolCode=SCB" + SFX);
        long q = 0;
        for (JsonNode l : a.path("pricedLines")) {
            assertThat(l.path("category").asText()).isEqualTo("CONSIGN");
            q += l.path("qty").asLong();
        }
        assertThat(q).as("%s", a).isEqualTo(4);

        JsonNode schools = data(get("/sales/transaction-statement/schools?partnerId=" + partner
                + "&fromDate=" + FROM + "&toDate=" + TO));
        boolean hasB = false;
        for (JsonNode s : schools) {
            hasB |= ("SCB" + SFX).equals(s.path("schoolCode").asText());
        }
        assertThat(hasB).as("위탁만 있는 학교: %s", schools).isTrue();
    }

    @Test
    @DisplayName("반품명세서(category=RETURN)에는 위탁 줄을 싣지 않는다")
    void 반품명세서_제외() {
        JsonNode d = statement("&category=RETURN");
        for (JsonNode l : d.path("pricedLines")) {
            assertThat(l.path("category").asText()).isNotEqualTo("CONSIGN");
        }
    }
}
