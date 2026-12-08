package com.daesung.sales.consignment;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * [출고/반품 조회] 위탁 줄이 조회 조건을 무시하던 결함 — 발주처 신고 2026-12-08 18:04.
 *
 * <p>운영 12/1~12/8 「반품」만 → 반품 36 + <b>마이맥북스 위탁출고 3줄</b>(매출·위탁출고로 보이는 줄),
 * 반품 소계(PARTNER)에 마이맥북스 60. 무상만 · 창고 11 · 출고유형 RETURN 도 같았다.
 * 위탁 줄에 거래분류·출고유형·창고 조건을 일부러 안 걸던 설계가 원인이다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("출고/반품 조회 — 위탁 줄도 거래분류·출고유형·창고 조건을 따른다(발주처 12/8)")
class ShippedConsignFilterIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-SF" + (System.nanoTime() % 1_000_000L);
    private static final String DAY = "2049-06-10";

    private Long partner;
    private Long main;
    private Long consign;
    private Long book;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients",
                Map.of("code", "SFS" + SFX, "name", "인쇄", "type", "NORMAL"));
        partner = createId("/masters/clients",
                Map.of("code", "SFP" + SFX, "name", "위탁조회거래처", "type", "NORMAL"));
        main = createId("/masters/warehouses",
                Map.of("code", "SFM" + SFX, "name", "본사물류", "type", "MAIN"));
        consign = createId("/masters/warehouses", Map.of("code", "SFC" + SFX, "name", "위탁창고",
                "type", "CONSIGN", "ownerClientId", partner));
        Map<String, Object> b = new HashMap<>();
        b.put("code", "SFB" + SFX);
        b.put("name", "위탁조회도서");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("salesDivision", "교재");
        book = createId("/masters/products", b);
        post("/stock/inbound", Map.of("processedDate", "2049-01-05", "supplierClientId", sup,
                "destinationWarehouseId", main,
                "items", List.of(Map.of("productId", book, "unitCost", 1000, "qty", 900))));

        // 일반 출고 5 · 반품 1 · 무상(교사용) 2 · 위탁출고 10 · 위탁반품 2
        entry("NORMAL_SHIP", 5);
        entry("RETURN", 1);
        entry("TEACHER_USE", 2);
        entry("CONSIGN_SHIP", 10);
        long coId = data(get("/consignment/pending?partnerId=" + partner)).path("items")
                .findValues("consignmentOutId").get(0).asLong();
        assertThat(post("/consignment/return", Map.of("processedDate", DAY,
                "items", List.of(Map.of("consignmentOutId", coId, "returnQty", 2))))
                .path("success").asBoolean()).isTrue();
    }

    private void entry(String type, int qty) {
        JsonNode r = post("/sales/entries", Map.of("salesDate", DAY, "partnerId", partner,
                "warehouseId", main, "items", List.of(Map.of("productId", book,
                        "shipmentType", type, "qty", qty, "unitPrice", 10000, "supplyRate", 70))));
        assertThat(r.path("success").asBoolean()).as("%s %s", type, r).isTrue();
    }

    /** (출고유형, 수량) 목록. */
    private List<String> rows(String extra) {
        JsonNode c = data(get("/sales/shipped?fromDate=" + DAY + "&toDate=" + DAY
                + "&partnerId=" + partner + "&shippedOnly=true&size=50" + extra)).path("content");
        List<String> out = new ArrayList<>();
        for (JsonNode r : c) {
            out.add(r.path("shipmentType").asText() + ":" + r.path("qty").asInt());
        }
        return out;
    }

    private long total(String extra) {
        return data(get("/sales/shipped?fromDate=" + DAY + "&toDate=" + DAY
                + "&partnerId=" + partner + "&shippedOnly=true&size=50" + extra)).path("totalElements").asLong();
    }

    private long partnerQty(String extra) {
        JsonNode g = data(get("/sales/shipped/group-totals?groupBy=PARTNER&fromDate=" + DAY
                + "&toDate=" + DAY + "&partnerId=" + partner + "&shippedOnly=true" + extra));
        long q = 0;
        for (JsonNode r : g) {
            q += r.path("qty").asLong();
        }
        return q;
    }

    @Test
    @DisplayName("★거래분류 「반품」만 — 위탁출고 줄이 안 붙고, 위탁반품 줄은 남는다 · 소계도 같다")
    void 반품만() {
        List<String> r = rows("&salesCategories=RETURN");
        assertThat(r).as("%s", r).noneMatch(x -> x.startsWith("CONSIGN_SHIP"));
        assertThat(r).as("일반 반품 1 + 위탁 반품 2: %s", r).hasSize(2);
        assertThat(total("&salesCategories=RETURN")).as("건수도 목록과 같다").isEqualTo(2);
        // 소계는 반품이 음수: 일반 반품 −1 + 위탁 반품 −2 = −3 (위탁출고 10 은 안 들어간다)
        assertThat(partnerQty("&salesCategories=RETURN")).isEqualTo(-3);
    }

    @Test
    @DisplayName("거래분류 「무상」만 — 위탁 줄이 하나도 안 붙는다")
    void 무상만() {
        List<String> r = rows("&salesCategories=FREE");
        assertThat(r).as("%s", r).containsExactly("TEACHER_USE:2");
        assertThat(total("&salesCategories=FREE")).isEqualTo(1);
        assertThat(partnerQty("&salesCategories=FREE")).isEqualTo(2);
    }

    @Test
    @DisplayName("★창고 — 본사 물류창고만 고르면 위탁창고 줄이 빠지고, 위탁창고만 고르면 위탁 줄만")
    void 창고() {
        List<String> m = rows("&warehouseIds=" + main);
        assertThat(m).as("%s", m).noneMatch(x -> x.startsWith("CONSIGN_SHIP"));
        List<String> c = rows("&warehouseIds=" + consign);
        assertThat(c).as("%s", c).allMatch(x -> x.startsWith("CONSIGN_SHIP") || x.startsWith("RETURN"));
        assertThat(c).as("%s", c).contains("CONSIGN_SHIP:10");
        assertThat(total("&warehouseIds=" + consign)).isEqualTo(c.size());
    }

    @Test
    @DisplayName("출고유형 RETURN 만 — 위탁출고 줄이 안 붙는다 / CONSIGN_SHIP 만 — 위탁출고만")
    void 출고유형() {
        assertThat(rows("&shipmentTypes=RETURN")).noneMatch(x -> x.startsWith("CONSIGN_SHIP"));
        assertThat(rows("&shipmentTypes=CONSIGN_SHIP")).containsExactly("CONSIGN_SHIP:10");
        assertThat(partnerQty("&shipmentTypes=CONSIGN_SHIP")).isEqualTo(10);
    }

    @Test
    @DisplayName("★빠지면 안 되는 쪽 — 「매출」만 고르면 위탁출고 줄이 그대로 나온다(위탁반품은 안 나옴)")
    void 매출만_위탁출고_유지() {
        List<String> r = rows("&salesCategories=SALE");
        assertThat(r).as("%s", r).contains("CONSIGN_SHIP:10", "NORMAL_SHIP:5");
        assertThat(r).as("위탁 반품은 반품이라 빠진다: %s", r).noneMatch(x -> x.startsWith("RETURN"));
        assertThat(total("&salesCategories=SALE")).isEqualTo(r.size());
        assertThat(partnerQty("&salesCategories=SALE")).as("출고 5 + 위탁 10").isEqualTo(15);
    }

    @Test
    @DisplayName("엑셀 내려받기도 같은 경로 — 「반품」만이면 위탁출고 줄이 없다")
    void 엑셀_같은경로() {
        org.springframework.http.HttpHeaders h = new org.springframework.http.HttpHeaders();
        h.setBearerAuth(token());
        String q = "?fromDate=" + DAY + "&toDate=" + DAY + "&partnerId=" + partner + "&shippedOnly=true";
        byte[] x = rest.exchange("/api/v1/sales/shipped/export" + q + "&salesCategories=RETURN",
                org.springframework.http.HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(h), byte[].class).getBody();
        byte[] all = rest.exchange("/api/v1/sales/shipped/export" + q,
                org.springframework.http.HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(h), byte[].class).getBody();
        assertThat(xlsxText(all)).as("조건 없으면 위탁출고 줄이 있다(확인 장치)").contains("|위탁출고|");
        assertThat(x).isNotNull();
        String text = xlsxText(x);
        // ‼️위탁 **반품** 줄은 남는 게 맞다(등록번호 칸에 원 위탁출고번호 OUT- 가 보인다).
        //   빠져야 하는 것은 출고유형 「위탁출고」 줄이다.
        assertThat(text).as("반품만 엑셀에 위탁출고 줄이 없어야 한다").doesNotContain("|위탁출고|");
        assertThat(text).as("위탁 반품 줄은 남는다").contains("CR-");
    }

    /** xlsx 의 공유 문자열을 이어 붙인다(셀 값 확인용). */
    private static String xlsxText(byte[] xlsx) {
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(xlsx))) {
            StringBuilder sb = new StringBuilder();
            for (var row : wb.getSheetAt(0)) {
                for (var cell : row) {
                    sb.append(cell.toString()).append('|');
                }
            }
            return sb.toString();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("조건 없음 — 위탁출고·위탁반품이 함께 나오고 등록번호 칸에 OUT-, 거래순번이 채워진다")
    void 전체_등록번호_거래순번() {
        JsonNode c = data(get("/sales/shipped?fromDate=" + DAY + "&toDate=" + DAY
                + "&partnerId=" + partner + "&shippedOnly=true&size=50")).path("content");
        boolean seen = false;
        for (JsonNode r : c) {
            if ("CONSIGN_SHIP".equals(r.path("shipmentType").asText())) {
                seen = true;
                assertThat(r.path("entryNo").asText()).as("%s", r).startsWith("OUT-");
                assertThat(r.path("tradeSeq").isNumber()).as("거래순번: %s", r).isTrue();
            }
        }
        assertThat(seen).isTrue();
    }
}
