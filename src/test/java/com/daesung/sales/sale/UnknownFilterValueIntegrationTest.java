package com.daesung.sales.sale;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * ★<b>모르는 값으로 거르면 0건 · 아는 값이면 나온다</b>(PM 12/3 「모르는 구분으로 걸러도 전체가 나오는 결함」).
 *
 * <p>문자열로 거르는 조건을 한 번에 훑는다 — 모르는 값을 조용히 버리면 <b>전체가 나와</b>
 * 담당자가 「그 구분이 이만큼」으로 읽는다. 「전체」 는 프론트가 아무것도 안 보낸다([프] 12/7 §4).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("문자열 필터 — 모르는 값 0건")
class UnknownFilterValueIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-UF" + (System.nanoTime() % 1_000_000L);
    private static final String YEAR = "2094";
    private static final String CAT = "U" + YEAR + "A";
    private static final String UNKNOWN = "없는값" + SFX;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients", Map.of("code", "UFS" + SFX, "name", "인쇄소", "type", "NORMAL"));
        Long partner = createId("/masters/clients", Map.of("code", "UFP" + SFX, "name", "필터거래처", "type", "NORMAL"));
        Long wh = createId("/masters/warehouses", Map.of("code", "UFW" + SFX, "name", "필터창고", "type", "MAIN"));
        post("/masters/sales-divisions", Map.of("code", "UFD" + SFX, "name", "필터구분" + SFX, "majorCategory", "TEXTBOOK"));
        Map<String, Object> p = new HashMap<>();
        p.put("code", "UFB" + SFX);
        p.put("name", "필터도서");
        p.put("contentType", "SELF");
        p.put("price", 10000);
        p.put("supplyRate", 70);
        p.put("catCode", CAT);
        p.put("catName", "필터분류");
        p.put("salesDivision", "UFD" + SFX);
        Long book = createId("/masters/products", p);
        post("/stock/inbound", Map.of("processedDate", YEAR + "-01-05", "supplierClientId", sup,
                "destinationWarehouseId", wh, "items", List.of(Map.of("productId", book, "unitCost", 3000, "qty", 50))));
        Map<String, Object> body = new HashMap<>();
        body.put("salesDate", YEAR + "-02-09");
        body.put("partnerId", partner);
        body.put("warehouseId", wh);
        body.put("items", List.of(Map.of("productId", book, "shipmentType", "NORMAL_SHIP",
                "unitPrice", 10000, "supplyRate", 70, "qty", 3)));
        assertThat(post("/sales/entries", body).path("success").asBoolean()).isTrue();
    }

    /** 응답 안 첫 목록(content·rows·items·lines)의 줄 수. 실패 응답이면 -1. */
    private int rows(String path) {
        JsonNode r = get(path);
        if (!r.path("success").asBoolean()) {
            return -1;
        }
        return firstList(r.path("data"));
    }

    private int firstList(JsonNode n) {
        if (n.isArray()) {
            return n.size();
        }
        for (String k : List.of("content", "rows", "items", "lines", "groups")) {
            if (n.path(k).isArray()) {
                return n.path(k).size();
            }
        }
        return 0;
    }

    @Test
    @DisplayName("★모르는 세부구분·분류 → 0건(또는 400) · 아는 값 → 나온다")
    void 모르는값_0건() {
        String d = "fromDate=" + YEAR + "-01-01&toDate=" + YEAR + "-12-31";
        Map<String, String[]> cases = new LinkedHashMap<>();
        cases.put("/sales/shipped divisions", new String[]{"/sales/shipped?" + d + "&divisions=", "UFD" + SFX});
        cases.put("/sales divisions", new String[]{"/sales?" + d + "&divisions=", "UFD" + SFX});
        cases.put("/sales/net-summary divisions", new String[]{"/sales/net-summary?" + d + "&divisions=", "UFD" + SFX});
        cases.put("/sales/net-summary catCodes", new String[]{"/sales/net-summary?" + d + "&catCodes=", CAT});
        cases.put("/stock/ledger catCodes", new String[]{"/stock/ledger?" + d + "&catCodes=", CAT});
        StringBuilder bad = new StringBuilder();
        for (Map.Entry<String, String[]> e : cases.entrySet()) {
            int known = rows(e.getValue()[0] + e.getValue()[1]);
            int unknown = rows(e.getValue()[0] + UNKNOWN);
            if (known <= 0 || unknown > 0) {
                bad.append(e.getKey()).append(" 아는값=").append(known).append(" 모르는값=").append(unknown).append("; ");
            }
        }
        assertThat(bad.toString()).as("모르는 값인데 줄이 나오거나, 아는 값인데 0건").isEmpty();
    }
}
