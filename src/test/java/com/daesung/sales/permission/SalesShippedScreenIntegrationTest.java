package com.daesung.sales.permission;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 출고/반품 조회를 <b>매출 조회와 다른 권한 칸</b>으로 가른다(발주처 2026-11-30).
 *
 * <p>두 화면이 <b>같은 경로</b>(`/sales`)를 파라미터 하나로 가르고 있어,
 * 권한(경로로 판정)으로는 나눌 수가 없었다 — 사용자/권한 관리에서 출고/반품 조회를 켜면
 * <b>통합 매출 조회까지 함께 켜졌다.</b>
 *
 * <p>그래서 전용 경로 `/sales/shipped` 를 두고 그 칸을 따로 만들었다.
 * 이 테스트가 지키는 것은 <b>두 가지</b>다 —
 * ① 새 경로가 <b>출고/반품 조회로 고정</b>된다(파라미터를 안 줘도).
 * ② 새 칸이 <b>`/sales/**` 보다 먼저</b> 걸린다(순서가 뒤집히면 칸이 아무 일도 안 한다).
 */
@DisplayName("출고/반품 조회 전용 경로·권한 칸")
class SalesShippedScreenIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-SS" + (System.nanoTime() % 1_000_000L);

    /**
     * ‼️<b>건수를 고정값으로 단정하지 않는다.</b> 이 조회는 다른 테스트가 만든 매출까지 세고,
     * 출고/반품 조회는 <b>위탁 미결 출고를 얹어</b> 통합 조회보다 <b>많을 수도</b> 있다
     * (실측: 통합 205줄 · 출고/반품 214줄). 비어 있는 DB 에서는 둘 다 0 이다.
     * → <b>내가 만든 한 건이 어느 쪽에 더해지는지</b>만 본다.
     */
    @Test
    @DisplayName("★`/sales/shipped` 는 파라미터 없이도 출고/반품 조회로 고정된다")
    void 전용경로는_출고반품조회로_고정() {
        String q = "?startDate=2000-01-01&endDate=2099-12-31&size=1";
        long allBefore = data(get("/sales" + q)).path("totalElements").asLong();
        long shipBefore = data(get("/sales/shipped" + q)).path("totalElements").asLong();

        // 창고를 안 고른 '미출고 매출' — 통합 조회에만 나오고 출고/반품 조회에는 안 나온다.
        Long partner = createId("/masters/clients",
                java.util.Map.of("code", "ZSS" + SFX, "name", "[TEST] 전용경로", "type", "NORMAL"));
        java.util.Map<String, Object> b = new java.util.HashMap<>();
        b.put("code", "ZSSP" + SFX);
        b.put("name", "[TEST] 미출고상품");
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("catCode", "S2098A02");
        b.put("catName", "전용경로검증");
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        b.put("stockManaged", false);          // 재고를 안 움직이므로 창고가 필요 없다
        Long product = createId("/masters/products", b);

        JsonNode made = post("/sales/entries", java.util.Map.of(
                "salesDate", "2045-07-01", "partnerId", partner,
                "items", java.util.List.of(java.util.Map.of(
                        "productId", product, "shipmentType", "NORMAL_SHIP",
                        "qty", 1, "unitPrice", 10000, "supplyRate", 70))));
        assertThat(made.path("success").asBoolean()).as("미출고 매출 등록: %s", made).isTrue();

        long allAfter = data(get("/sales" + q)).path("totalElements").asLong();
        long shipAfter = data(get("/sales/shipped" + q)).path("totalElements").asLong();

        assertThat(allAfter - allBefore).as("통합 매출 조회에는 더해져야 한다").isEqualTo(1L);
        assertThat(shipAfter - shipBefore)
                .as("‼️전용 경로가 걸러지지 않으면 여기에도 더해진다 — 고정이 안 된 것이다")
                .isZero();

        // 전용 경로 = shippedOnly=true 와 같은 결과
        assertThat(shipAfter)
                .as("‼️전용 경로와 shippedOnly=true 가 다르면 두 화면 숫자가 갈린다")
                .isEqualTo(data(get("/sales" + q + "&shippedOnly=true")).path("totalElements").asLong());
    }

    @Test
    @DisplayName("★★새 칸이 `/sales/**` 보다 먼저 걸린다 — 물류는 열리고 매출 조회는 닫힌 채")
    void 새칸이_먼저_걸린다() {
        JsonNode rows = data(get("/permissions/screens"));
        JsonNode shipped = null;
        JsonNode sales = null;
        for (JsonNode x : rows) {
            if ("SALES_SHIPPED".equals(x.path("code").asText())) {
                shipped = x;
            }
            if ("SALES".equals(x.path("code").asText())) {
                sales = x;
            }
        }
        assertThat(shipped).as("‼️출고/반품조회 칸이 없다 — V135 가 안 돌았다").isNotNull();
        assertThat(sales).isNotNull();

        assertThat(roleOf(shipped, "LOGISTICS"))
                .as("물류는 출고/반품 조회를 볼 수 있어야 한다").isEqualTo("READ");
        assertThat(roleOf(sales, "LOGISTICS"))
                .as("‼️그래도 통합 매출 조회는 닫힌 채여야 한다(발주처 요구)").isEqualTo("NONE");
    }

    private String roleOf(JsonNode screen, String role) {
        for (JsonNode r : screen.path("roles")) {
            if (role.equals(r.path("role").asText())) {
                return r.path("permission").asText();
            }
        }
        return null;
    }
}
