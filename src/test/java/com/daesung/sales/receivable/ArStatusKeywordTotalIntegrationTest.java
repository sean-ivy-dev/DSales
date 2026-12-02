package com.daesung.sales.receivable;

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
 * 외상매출현황 — <b>검색어를 걸면 합계·소계도 함께 좁혀진다</b>(PM 2026-12-02).
 *
 * <p>‼️예전엔 합계·소계를 그대로 뒀다 — 「걸러진 것만의 합으로 바꾸면 '전체 잔액'이
 * 아니게 된다」는 생각이었다. 그런데 화면에서 거래처를 검색하면 <b>보이는 줄은 몇 개인데
 * 합계는 260 곳 전체</b>라 담당자가 그 거래처 잔액으로 읽는다.
 *
 * <p>★레거시에는 <b>검색어 칸이 아예 없다</b>({@code 외상매출현황조회.vb} 전수 확인) —
 * 우리가 더한 기능이라 레거시 근거가 없고, PM 판단이 기준이다.
 *
 * <p>★<b>엑셀도 같은 값을 받는다</b> — 전엔 엑셀이 검색어를 안 받아 화면에서 검색하고
 * 엑셀을 받으면 다른 표가 나왔다.
 *
 * <p>★검증은 <b>자기 거래처로 범위를 좁힌다</b> — 전역 조회라 다른 테스트가 거래처를
 * 추가하면 전체 합계 단정은 깨진다(테스트 격리 규율).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("외상매출현황 검색어 합계(PM 2026-12-02)")
class ArStatusKeywordTotalIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-KT" + (System.nanoTime() % 1_000_000L);
    /** 다른 테스트의 전역 집계와 겹치지 않는 해. */
    private static final int YEAR = 2089;

    private Long warehouse;
    private Long product;
    private Long one;
    private Long two;

    @BeforeAll
    void seed() {
        token();
        Long supplier = createId("/masters/clients",
                Map.of("code", "KTS" + SFX, "name", "인쇄소", "type", "NORMAL"));
        // ‼️검색어로 **하나만** 걸리게 이름을 가른다(접미어만으로 찾는다 — 접두어를 섞지 않는다).
        one = createId("/masters/clients",
                Map.of("code", "KTA" + SFX, "name", "합계검증갑" + SFX, "type", "NORMAL"));
        two = createId("/masters/clients",
                Map.of("code", "KTB" + SFX, "name", "합계검증을" + SFX, "type", "NORMAL"));
        warehouse = createId("/masters/warehouses",
                Map.of("code", "KTW" + SFX, "name", "합계검증창고", "type", "MAIN"));

        Map<String, Object> b = new HashMap<>();
        b.put("code", "KTP" + SFX);
        b.put("name", "합계검증 교재");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("catCode", "A" + YEAR + "A01");
        b.put("catName", "합계검증분류");
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        product = createId("/masters/products", b);

        post("/stock/inbound", Map.of("processedDate", YEAR + "-01-05", "supplierClientId", supplier,
                "destinationWarehouseId", warehouse,
                "items", List.of(Map.of("productId", product, "unitCost", 1000, "qty", 1000))));

        sale(one, 100);   // 70만
        sale(two, 50);    // 35만
    }

    @Test
    @DisplayName("검색어로 한 곳만 남기면 합계도 그 한 곳 금액이다")
    void totalFollowsKeyword() {
        // ① 검색어 없이 — 두 곳이 다 들어 있고 합계는 둘 이상이다(다른 거래처도 섞인다).
        JsonNode all = data(get("/closing/ar-status?fromDate=" + YEAR + "-01-01"
                + "&toDate=" + YEAR + "-12-31"));
        long allTotal = all.path("total").path("saleAmount").asLong();
        assertThat(allTotal).as("둘을 합친 105만 이상").isGreaterThanOrEqualTo(1_050_000L);

        // ② 「갑」만 검색 — 줄도 하나, **합계도 70만**.
        JsonNode only = data(get("/closing/ar-status?fromDate=" + YEAR + "-01-01"
                + "&toDate=" + YEAR + "-12-31&keyword=합계검증갑" + SFX));
        long n = 0;
        for (JsonNode r : only.path("rows")) {
            if ("DETAIL".equals(r.path("rowType").asText())) {
                n++;
                assertThat(r.path("partnerId").asLong()).isEqualTo(one);
            }
        }
        assertThat(n).as("거래처 행은 하나").isEqualTo(1);
        assertThat(only.path("total").path("saleAmount").asLong())
                .as("‼️합계가 **보이는 줄의 합**이어야 한다").isEqualTo(700_000L);
        assertThat(only.path("total").path("rowType").asText()).isEqualTo("TOTAL");

        // 매출처 소계도 같은 금액, 매입처 소계는 대상이 없어 비어 있다.
        assertThat(only.path("salesSubtotal").path("saleAmount").asLong()).isEqualTo(700_000L);
        assertThat(only.path("purchaseSubtotal").isNull()
                || only.path("purchaseSubtotal").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("검색어가 없으면 전체 합계 그대로다 — 동작이 바뀌지 않는다")
    void noKeywordKeepsEverything() {
        JsonNode a = data(get("/closing/ar-status?fromDate=" + YEAR + "-01-01"
                + "&toDate=" + YEAR + "-12-31"));
        JsonNode b = data(get("/closing/ar-status?fromDate=" + YEAR + "-01-01"
                + "&toDate=" + YEAR + "-12-31&keyword="));
        assertThat(b.path("total").path("saleAmount").asLong())
                .isEqualTo(a.path("total").path("saleAmount").asLong());
    }

    @Test
    @DisplayName("엑셀도 검색어를 받는다 — 화면과 같은 표가 나온다")
    void exportTakesKeyword() {
        byte[] withKw = getBytes("/closing/ar-status/export?fromDate=" + YEAR + "-01-01"
                + "&toDate=" + YEAR + "-12-31&keyword=합계검증갑" + SFX).getBody();
        byte[] without = getBytes("/closing/ar-status/export?fromDate=" + YEAR + "-01-01"
                + "&toDate=" + YEAR + "-12-31").getBody();
        assertThat(withKw).as("파일이 나온다").isNotEmpty();
        // ‼️검색어를 넣으면 줄이 줄어 **파일 크기가 달라야** 한다 — 같으면 칸을 무시한 것이다.
        assertThat(withKw.length).isNotEqualTo(without.length);
    }

    private void sale(Long partner, int qty) {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", product);
        item.put("shipmentType", "NORMAL_SHIP");
        item.put("unitPrice", 10000);
        item.put("supplyRate", 70);
        item.put("qty", qty);
        JsonNode r = post("/sales/entries", Map.of(
                "salesDate", YEAR + "-03-10", "partnerId", partner, "warehouseId", warehouse,
                "items", List.of(item)));
        assertThat(r.path("success").asBoolean()).as("매출: %s", r).isTrue();
    }
}
