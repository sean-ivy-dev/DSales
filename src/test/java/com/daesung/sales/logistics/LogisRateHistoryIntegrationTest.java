package com.daesung.sales.logistics;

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
 * 물류비 단가 <b>수정 이력</b>(9번 ② · 발주처 2026-12-02 확정).
 *
 * <p>‼️<b>바뀌기 전 값이 어디에도 안 남았다</b> — 그래서 「시행코드 1006 · 3566 이 왜
 * 달라졌나」를 되짚을 수가 없었다. 이 테스트가 그 회귀를 고정한다.
 *
 * <p>★<b>DSRE 가 꺼진 환경</b>({@code daesung.dsre.enabled=false})이라 DSRE 시행 단가 경로는
 * 탈 수 없다. 여기서는 <b>우리 상품 단가 축</b>(product_logis_rate)을 검증한다 —
 * 두 축은 따로 남으므로 이쪽만으로도 「바뀐 칸만 남는다」 규칙이 고정된다.
 *
 * <p>★<b>케이스마다 자기 단가 행을 새로 만든다</b> — 처음엔 한 행을 공유했다가
 * JUnit 메서드 순서에 따라 결과가 갈려 깨졌다(한 테스트가 고친 값을 다음 테스트가 봤다).
 * 검증도 <b>자기 상품으로 범위를 좁힌다</b>(이력은 전역 조회다).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("물류비 단가 수정 이력(9번 ②)")
class LogisRateHistoryIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-RH" + (System.nanoTime() % 1_000_000L);
    private static final int YEAR = 2093;

    private int packType;

    @BeforeAll
    void seed() {
        token();
        // ‼️**다른 테스트와 대역이 겹치면 안 된다** — 400 대역은
        //   ProductLogisRateIntegrationTest 의 일괄반영 대상이라, 겹치면 그 테스트가
        //   내 작업구분까지 덮어 **단가가 바뀌어** 깨진다(실제로 깨졌다).
        packType = 700 + (int) (System.nanoTime() % 50);
        post("/masters/work-types", Map.of(
                "packType", packType, "name", "이력검증구분" + SFX,
                "paper", 50, "omr", 60, "etc", 70,
                "label", 80, "basic", 90, "trade", 100));
    }

    @Test
    @DisplayName("개별 수정 — 바꾼 칸만 이력에 남는다")
    void manualUpdateLeavesOnlyChangedFields() {
        Fixture f = newRate("A");
        // 시험지 50 → 55 하나만 바꾼다(나머지는 보내지 않는다).
        put("/logistics-costs/products/" + f.rateId, Map.of("paper", 55));

        List<JsonNode> mine = historyOf(f.productId);
        assertThat(mine).as("이력이 남는다").hasSize(1);

        JsonNode row = mine.get(0);
        // ‼️바뀐 칸만 — 일곱 칸을 다 남기면 읽을 수 없다.
        assertThat(row.path("fieldCode").asText()).isEqualTo("paper");
        assertThat(row.path("oldValue").asText()).isEqualTo("50");
        assertThat(row.path("newValue").asText()).isEqualTo("55");
        assertThat(row.path("fieldName").asText()).isEqualTo("시험지단가");
        assertThat(row.path("source").asText()).isEqualTo("MANUAL");
        assertThat(row.path("sourceName").asText()).isEqualTo("개별 수정");
        assertThat(row.path("productCode").asText()).isEqualTo(f.code);
        assertThat(row.path("changedBy").asText()).isNotEmpty();
        // 우리 상품 단가 축이라 시행코드는 비어 있다(DSRE 축과 따로 남는다).
        // ‼️null 인 칸은 응답에서 **아예 빠질 수 있다** — isNull() 만 보면 틀린다.
        assertThat(row.path("dtlCd").isNull() || row.path("dtlCd").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("값이 그대로면 이력이 안 생긴다")
    void noChangeNoHistory() {
        Fixture f = newRate("B");
        // 작업구분 기준단가와 **같은 값**을 보낸다 — 바뀐 것이 없다.
        Map<String, Object> same = new HashMap<>();
        same.put("paper", 50);
        same.put("omr", 60);
        same.put("etc", 70);
        put("/logistics-costs/products/" + f.rateId, same);
        assertThat(historyOf(f.productId)).as("같은 값은 줄이 안 생긴다").isEmpty();
    }

    @Test
    @DisplayName("여러 칸을 한 번에 바꾸면 칸마다 한 줄씩 남는다")
    void multipleFields() {
        Fixture f = newRate("C");
        Map<String, Object> b = new HashMap<>();
        b.put("omr", 66);
        b.put("label", 88);
        put("/logistics-costs/products/" + f.rateId, b);

        List<String> fields = new ArrayList<>();
        historyOf(f.productId).forEach(r -> fields.add(r.path("fieldCode").asText()));
        assertThat(fields).containsExactlyInAnyOrder("omr", "label");
    }

    @Test
    @DisplayName("작업구분을 바꾸면 그 변경도 남는다")
    void packTypeChangeRecorded() {
        Fixture f = newRate("D");
        int other = packType + 50;   // 같은 이유로 내 대역 안에서도 떨어뜨린다
        post("/masters/work-types", Map.of(
                "packType", other, "name", "이력검증구분2" + SFX,
                "paper", 11, "omr", 22, "etc", 33, "label", 44, "basic", 55, "trade", 66));
        put("/logistics-costs/products/" + f.rateId, Map.of("packType", other));

        List<String> fields = new ArrayList<>();
        historyOf(f.productId).forEach(r -> fields.add(r.path("fieldCode").asText()));
        assertThat(fields).as("작업구분과 그에 딸린 단가가 함께 남는다").contains("packType");
    }

    @Test
    @DisplayName("목록 조회가 출처로 좁혀지고 페이징이 서버에서 된다")
    void listAndPaging() {
        Fixture f = newRate("E");
        put("/logistics-costs/products/" + f.rateId, Map.of("paper", 51));
        put("/logistics-costs/products/" + f.rateId, Map.of("paper", 52));

        JsonNode page = data(get("/logistics-costs/rates/history?source=MANUAL&page=0&size=1"));
        assertThat(page.path("content").size()).as("한 페이지에 한 줄").isEqualTo(1);
        assertThat(page.path("totalElements").asLong()).as("전체 건수는 서버가 센다")
                .isGreaterThanOrEqualTo(2);
        assertThat(page.path("content").get(0).path("source").asText()).isEqualTo("MANUAL");

        // 없는 기간으로 좁히면 빈 목록(400 이 아니다).
        JsonNode none = data(get("/logistics-costs/rates/history"
                + "?fromDate=2000-01-01&toDate=2000-01-02"));
        assertThat(none.path("content").size()).isZero();
    }

    @Test
    @DisplayName("시행코드별 이력 조회는 DSRE 축만 본다 — 우리 상품 축은 섞이지 않는다")
    void dtlCdHistoryIsSeparate() {
        Fixture f = newRate("F");
        put("/logistics-costs/products/" + f.rateId, Map.of("paper", 57));
        // 우리 상품 단가만 고쳤으므로 임의의 시행코드 이력은 비어 있어야 한다.
        JsonNode rows = data(get("/logistics-costs/rates/999999/history"));
        assertThat(rows.isArray()).isTrue();
        assertThat(rows.size()).isZero();
    }

    /** 내 상품의 이력만 — 전역 조회라 자기 데이터로 좁힌다. */
    private List<JsonNode> historyOf(long productId) {
        JsonNode page = data(get("/logistics-costs/rates/history?size=200"));
        List<JsonNode> mine = new ArrayList<>();
        page.path("content").forEach(r -> {
            if (r.path("productId").isNumber() && r.path("productId").asLong() == productId) {
                mine.add(r);
            }
        });
        return mine;
    }

    /** 케이스마다 자기 상품·단가 행을 새로 만든다(순서 의존 제거). */
    private Fixture newRate(String tag) {
        String code = "RH" + tag + SFX;
        Map<String, Object> b = new HashMap<>();
        b.put("code", code);
        b.put("name", "이력검증교재" + code);
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 70);
        b.put("catCode", "P" + YEAR + "A");
        b.put("catName", "이력분류");
        b.put("priceVisible", true);
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        long productId = createId("/masters/products", b);
        // ‼️응답은 `{rate:{...}, warnings:[]}` 모양 — id 는 **rate 안**에 있다.
        long rateId = data(post("/logistics-costs/products",
                Map.of("productId", productId, "packType", packType)))
                .path("rate").path("id").asLong();
        assertThat(rateId).as("단가 행이 만들어진다").isPositive();
        return new Fixture(productId, rateId, code);
    }

    private record Fixture(long productId, long rateId, String code) {
    }
}
