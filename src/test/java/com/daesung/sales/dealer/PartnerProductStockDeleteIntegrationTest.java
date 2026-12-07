package com.daesung.sales.dealer;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * 특약점 재고현황 행 <b>일괄 삭제</b>(PM 확정 2026-12-07 (가)안).
 *
 * <p>‼️<b>왜 만들었나</b> — 시딩은 <b>덮어쓰기만</b> 한다. 이관으로 들어온 93행 중
 * 「거래 안 하는 곳 7행 + 폐기 예정 4행」을 <b>빼야</b> 하는데 지우는 길이 없었다.
 * 수량을 0 으로 덮으면 줄이 남아 화면에 계속 보인다.
 *
 * <p>★검증은 <b>자기 거래처로 범위를 좁힌다</b>(전역 조회다).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
// ‼️**순서가 뜻을 가진다** — 지우기 → 또 지우기(없는 줄) → 되돌리기.
//   순서를 안 박으면 JUnit 이 뒤섞어 앞 케이스가 기대한 상태가 깨진다(실제로 깨졌다).
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("재고현황 행 삭제(PM 2026-12-07)")
class PartnerProductStockDeleteIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-SD" + (System.nanoTime() % 1_000_000L);
    private static final int YEAR = 2085;

    private String partnerCode;
    private String keepCode;
    private String dropCode;

    @BeforeAll
    void seed() {
        token();
        partnerCode = "SDP" + SFX;
        createId("/masters/clients", Map.of(
                "code", partnerCode, "name", "삭제검증특약점" + SFX,
                "clientCategory", "특약점", "type", "NORMAL"));
        keepCode = "SDA" + SFX;
        dropCode = "SDB" + SFX;
        product(keepCode, "남길 교재");
        product(dropCode, "지울 교재");
        // 시딩으로 두 줄을 넣는다 — 이관으로 들어온 행과 같은 모양이다.
        JsonNode r = post("/masters/partner-product-stock/seed-baseline", Map.of("items", List.of(
                Map.of("partnerCode", partnerCode, "productCode", keepCode,
                        "purchaseQty", 30, "returnQty", 5, "stockQty", 25),
                Map.of("partnerCode", partnerCode, "productCode", dropCode,
                        "purchaseQty", 50, "returnQty", 2, "stockQty", 48))));
        assertThat(data(r).path("succeeded").asInt()).as("시딩: %s", r).isEqualTo(2);
    }

    @Test
    @Order(1)
    @DisplayName("★지운 줄만 사라지고, 지운 값을 돌려준다")
    void deleteOne() {
        assertThat(mine()).as("처음엔 두 줄").hasSize(2);

        JsonNode r = del("/masters/partner-product-stock", Map.of(
                "items", List.of(Map.of("partnerCode", partnerCode, "productCode", dropCode)),
                "reason", "거래 안 하는 곳 — 시험"));
        JsonNode d = data(r);
        assertThat(r.path("success").asBoolean()).as("삭제: %s", r).isTrue();
        assertThat(d.path("requested").asInt()).isEqualTo(1);
        assertThat(d.path("deleted").asInt()).isEqualTo(1);
        assertThat(d.path("notFound").asInt()).isZero();
        assertThat(d.path("failures").size()).isZero();

        // ‼️지운 값을 돌려줘야 한다 — 되돌릴 때 그 값으로 다시 시딩한다.
        JsonNode rm = d.path("removed").get(0);
        assertThat(rm.path("productCode").asText()).isEqualTo(dropCode);
        assertThat(rm.path("purchaseQty").asInt()).isEqualTo(50);
        assertThat(rm.path("returnQty").asInt()).isEqualTo(2);
        assertThat(rm.path("stockQty").asInt()).isEqualTo(48);

        // 남길 줄은 그대로, 지운 줄은 **사라진다**(0 으로 남지 않는다).
        List<JsonNode> after = mine();
        assertThat(after).hasSize(1);
        assertThat(after.get(0).path("productCode").asText()).isEqualTo(keepCode);
        assertThat(after.get(0).path("stockQty").asInt()).isEqualTo(25);
    }

    @Test
    @Order(2)
    @DisplayName("‼️없는 줄을 지워도 오류가 아니다 — 두 번 돌려도 같다")
    void deletingMissingIsNotAnError() {
        JsonNode r = del("/masters/partner-product-stock", Map.of(
                "items", List.of(Map.of("partnerCode", partnerCode, "productCode", dropCode)),
                "reason", "두 번째 — 이미 없다"));
        assertThat(r.path("success").asBoolean()).as("두 번째도 성공해야 한다: %s", r).isTrue();
        JsonNode d = data(r);
        assertThat(d.path("deleted").asInt()).isZero();
        assertThat(d.path("notFound").asInt()).as("없는 줄은 notFound 로 센다").isEqualTo(1);
        assertThat(d.path("failures").size()).isZero();
    }

    @Test
    @Order(3)
    @DisplayName("지운 값으로 다시 시딩하면 원래대로 돌아온다")
    void canRestore() {
        post("/masters/partner-product-stock/seed-baseline", Map.of("items", List.of(
                Map.of("partnerCode", partnerCode, "productCode", dropCode,
                        "purchaseQty", 50, "returnQty", 2, "stockQty", 48))));
        List<JsonNode> back = mine();
        assertThat(back).hasSize(2);
        JsonNode x = back.stream()
                .filter(n -> dropCode.equals(n.path("productCode").asText())).findFirst().orElseThrow();
        assertThat(x.path("purchaseQty").asInt()).isEqualTo(50);
        assertThat(x.path("stockQty").asInt()).isEqualTo(48);
    }

    /** 내 거래처 줄만 — 전역 조회라 자기 데이터로 좁힌다. */
    private List<JsonNode> mine() {
        JsonNode rows = data(get("/masters/partner-product-stock"));
        List<JsonNode> out = new java.util.ArrayList<>();
        rows.forEach(n -> {
            if (partnerCode.equals(n.path("partnerCode").asText())) {
                out.add(n);
            }
        });
        return out;
    }

    private void product(String code, String name) {
        Map<String, Object> b = new HashMap<>();
        b.put("code", code);
        b.put("name", name);
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("catCode", "A" + YEAR + "A01");
        b.put("catName", "삭제검증분류");
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        createId("/masters/products", b);
    }
}
