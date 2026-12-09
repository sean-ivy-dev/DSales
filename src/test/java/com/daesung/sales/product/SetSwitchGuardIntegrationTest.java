package com.daesung.sales.product;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * 직접 붙인 자재가 있는 단품을 세트로 바꾸지 못하게 — PM 2026-12-08 · 12/1 D.CODE 0회차 사고.
 *
 * <p>운영: 11/28 22:20 두 0회차 도서가 세트로 바뀐 채 12/1 교사용 40부가 나갔고 자재가 빠지지 않았다
 * (세트 출고는 자재를 안 뺀다). 「구성 없는 세트」 전체를 막으면 운영 2027 SET 24개를 못 고치므로
 * 사고 모양만 막는다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("세트 전환 막기 — 직접 연결 자재 있음 + 구성 상품 없음 (PM 12/8)")
class SetSwitchGuardIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-SG" + (System.nanoTime() % 1_000_000L);

    @BeforeAll
    void seed() {
        token();
    }

    private Long book(String code) {
        Map<String, Object> b = new HashMap<>();
        b.put("code", code + SFX);
        b.put("name", code);
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("salesDivision", "교재");
        return createId("/masters/products", b);
    }

    private Long material(String code) {
        return createId("/masters/materials", Map.of(
                "code", code + SFX, "name", code, "materialType", "EXAM_PAPER"));
    }

    @Test
    @DisplayName("★자재를 직접 붙인 단품을 세트로 바꾸면 거부 — 이유가 문구에 보인다")
    void 직접자재_단품_세트전환_거부() {
        Long p = book("SGA");
        assertThat(post("/masters/products/" + p + "/materials",
                Map.of("materialId", material("SGM1"), "qtyPerSet", 1)).path("success").asBoolean()).isTrue();

        JsonNode r = put("/masters/products/" + p, Map.of("set", true));
        assertThat(r.path("success").asBoolean()).as("%s", r).isFalse();
        assertThat(r.path("error").path("message").asText())
                .contains("구성 상품이 없는 도서는 세트로 저장할 수 없습니다")
                .contains("자재가 빠지지 않습니다");
        // 막혔으니 단품 그대로
        assertThat(data(get("/masters/products/" + p)).path("set").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("막히면 안 되는 쪽 — 자재 없는 도서는 세트로 바꿀 수 있다(운영 2027 SET 24개와 같은 모양)")
    void 자재없음_세트전환_허용() {
        Long p = book("SGB");
        JsonNode r = put("/masters/products/" + p, Map.of("set", true));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
        assertThat(data(get("/masters/products/" + p)).path("set").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("막히면 안 되는 쪽 — 이미 세트인 도서는 값을 고쳐도 막지 않는다")
    void 이미세트_수정_허용() {
        Long p = book("SGC");
        assertThat(put("/masters/products/" + p, Map.of("set", true)).path("success").asBoolean()).isTrue();
        assertThat(post("/masters/products/" + p + "/materials",
                Map.of("materialId", material("SGM2"), "qtyPerSet", 1)).path("success").asBoolean()).isTrue();
        JsonNode r = put("/masters/products/" + p, Map.of("set", true, "price", 12000));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
    }
}
