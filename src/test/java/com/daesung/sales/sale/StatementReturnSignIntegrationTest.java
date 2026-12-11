package com.daesung.sales.sale;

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
 * ‼️<b>매출액 정리(/sales/statement)는 반품을 뺀다</b> — 2026-12-11 박희원 과장님 11월 대조:
 * 반품이 있는 46개 상품이 모두 「반품의 2배」만큼 많았다(반품이 양수로 저장돼 그대로 더해졌다).
 * 레거시 매출액정리는 반품이 음수라 합이 순매출이다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("매출액 정리 — 반품 부호")
class StatementReturnSignIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-RS" + (System.nanoTime() % 1_000_000L);
    private static final String YEAR = "2095";
    private Long partner;
    private Long book;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients", Map.of("code", "RSS" + SFX, "name", "인쇄소", "type", "NORMAL"));
        partner = createId("/masters/clients", Map.of("code", "RSP" + SFX, "name", "반품거래처", "type", "NORMAL"));
        Long wh = createId("/masters/warehouses", Map.of("code", "RSW" + SFX, "name", "반품창고", "type", "MAIN"));
        Map<String, Object> b = new HashMap<>();
        b.put("code", "RSB" + SFX);
        b.put("name", "반품부호도서");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("catCode", "R" + YEAR + "A");
        b.put("catName", "반품분류");
        b.put("salesDivision", "교재");
        book = createId("/masters/products", b);
        post("/stock/inbound", Map.of("processedDate", YEAR + "-01-05", "supplierClientId", sup,
                "destinationWarehouseId", wh, "items", List.of(Map.of("productId", book, "unitCost", 1000, "qty", 100))));
        assertThat(post("/sales/entries", Map.of("salesDate", YEAR + "-03-10", "partnerId", partner, "warehouseId", wh,
                "items", List.of(Map.of("productId", book, "shipmentType", "NORMAL_SHIP",
                        "unitPrice", 10000, "supplyRate", 70, "qty", 10)))).path("success").asBoolean()).isTrue();
        assertThat(post("/sales/entries", Map.of("salesDate", YEAR + "-03-12", "partnerId", partner,
                "items", List.of(Map.of("productId", book, "shipmentType", "RETURN",
                        "unitPrice", 10000, "supplyRate", 70, "qty", 3)))).path("success").asBoolean()).isTrue();
    }

    private JsonNode bookRow(String extra) {
        for (JsonNode r : data(get("/sales/statement?fromDate=" + YEAR + "-03-01&toDate=" + YEAR + "-03-31&partnerId="
                + partner + extra)).path("rows")) {
            if (("RSB" + SFX).equals(r.path("bookCode").asText())) {
                return r;
            }
        }
        return null;
    }

    @Test
    @DisplayName("★매출 10 · 반품 3 → 수량 7 · 금액 49,000 (전엔 13 · 91,000)")
    void 반품을_뺀다() {
        JsonNode r = bookRow("");
        assertThat(r).as("도서 줄이 없다").isNotNull();
        assertThat(r.path("qty").asLong()).isEqualTo(7);
        assertThat(r.path("amount").asLong()).isEqualTo(49_000);
    }

    @Test
    @DisplayName("★구분 「반품」만 → 음수(레거시와 같은 모양)")
    void 반품만_음수() {
        JsonNode r = bookRow("&kind=RETURN");
        assertThat(r).isNotNull();
        assertThat(r.path("qty").asLong()).isEqualTo(-3);
        assertThat(r.path("amount").asLong()).isEqualTo(-21_000);
    }
}
