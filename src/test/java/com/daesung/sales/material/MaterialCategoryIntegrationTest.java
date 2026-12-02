package com.daesung.sales.material;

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
 * 자재 <b>분류 칸</b>(9번 ① · 발주처 2026-12-02 확정).
 *
 * <p>자재에 칸이 여섯뿐이고 분류 칸이 없었다. 선택지는 <b>도서 분류를 그대로</b> 쓰고
 * 맨 위에 <b>「공통」</b>을 붙인다. 정렬은 「공통 → 연도 내림차순 → 연도 없는 것」.
 *
 * <p>★검증은 <b>자기 데이터로 범위를 좁힌다</b> — 자재·분류는 전역 조회라
 * 다른 테스트가 행을 추가하면 전체 건수 단정은 깨진다(테스트 격리 규율).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("자재 분류 칸(9번 ①)")
class MaterialCategoryIntegrationTest extends IntegrationTestSupport {

    /** ‼️접미어만으로 찾는다 — 접두어를 섞으면 다른 픽스처를 못 찾는다(규율). */
    private static final String SFX = "-MC" + (System.nanoTime() % 1_000_000L);

    /** 이 테스트만 쓰는 분류 — 다른 테스트와 겹치지 않게 연도를 멀리 둔다. */
    private static final String CAT_NEW = "S2095A" + (System.nanoTime() % 100L);
    private static final String CAT_OLD = "S2011A" + (System.nanoTime() % 100L);

    private Long matWithCat;
    private Long matCommon;
    private Long matNoCat;

    @BeforeAll
    void seed() {
        token();
        // 분류 선택지는 **도서 분류에서** 온다 — 도서를 먼저 만든다.
        product("MCPN" + SFX, "최신연도 도서", CAT_NEW, "2095 시험분류");
        product("MCPO" + SFX, "옛연도 도서", CAT_OLD, "2011 시험분류");

        matWithCat = createId("/masters/materials", Map.of(
                "name", "분류있음 시험지" + SFX, "materialType", "EXAM_PAPER",
                "catCode", CAT_NEW));
        matCommon = createId("/masters/materials", Map.of(
                "name", "공통 OMR" + SFX, "materialType", "OMR", "catCode", "COMMON"));
        matNoCat = createId("/masters/materials", Map.of(
                "name", "분류없음 라벨" + SFX, "materialType", "LABEL"));
    }

    @Test
    @DisplayName("선택지는 「공통」이 맨 위이고, 그 뒤는 연도 내림차순이다")
    void categories() {
        JsonNode rows = data(get("/masters/materials/categories"));
        assertThat(rows.isArray()).isTrue();
        assertThat(rows.size()).isGreaterThan(1);

        // 맨 위는 반드시 공통.
        assertThat(rows.get(0).path("catCode").asText()).isEqualTo("COMMON");
        assertThat(rows.get(0).path("catName").asText()).isEqualTo("공통");

        // 연도가 있는 것은 연도가 없는 것보다 **앞**에 오고, 연도끼리는 내림차순이다.
        List<Integer> years = new ArrayList<>();
        int firstNullYearAt = -1;
        for (int i = 1; i < rows.size(); i++) {
            JsonNode r = rows.get(i);
            if (r.path("year").isNull() || r.path("year").isMissingNode()) {
                if (firstNullYearAt < 0) {
                    firstNullYearAt = i;
                }
            } else {
                years.add(r.path("year").asInt());
                // 연도 없는 것이 먼저 나왔는데 뒤에 연도가 또 나오면 정렬이 깨진 것이다.
                assertThat(firstNullYearAt).as("연도 없는 분류는 맨 아래로 모인다").isLessThan(0);
            }
        }
        assertThat(years).isSortedAccordingTo((a, b) -> Integer.compare(b, a));

        // 내가 넣은 두 분류가 둘 다 선택지에 있고, 최신이 옛것보다 앞이다.
        int posNew = indexOf(rows, CAT_NEW);
        int posOld = indexOf(rows, CAT_OLD);
        assertThat(posNew).as("최신 연도 분류가 선택지에 있다").isGreaterThan(0);
        assertThat(posOld).as("옛 연도 분류가 선택지에 있다").isGreaterThan(0);
        assertThat(posNew).as("최신 연도가 위로 온다").isLessThan(posOld);
    }

    @Test
    @DisplayName("등록 때 코드만 주면 분류명을 서버가 채운다")
    void catNameFilledByServer() {
        JsonNode m = data(get("/masters/materials?keyword=" + "분류있음 시험지" + SFX));
        JsonNode row = m.get(0);
        assertThat(row.path("catCode").asText()).isEqualTo(CAT_NEW);
        assertThat(row.path("catName").asText()).isEqualTo("2095 시험분류");

        // 공통은 이름이 「공통」으로 채워진다.
        JsonNode c = data(get("/masters/materials?keyword=" + "공통 OMR" + SFX));
        assertThat(c.get(0).path("catName").asText()).isEqualTo("공통");
    }

    @Test
    @DisplayName("기존 자재는 빈 칸이 정상 — 자동으로 채우지 않는다")
    void noCategoryStaysEmpty() {
        JsonNode m = data(get("/masters/materials?keyword=" + "분류없음 라벨" + SFX));
        JsonNode row = m.get(0);
        assertThat(row.path("catCode").isNull() || row.path("catCode").asText().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("분류로 거를 수 있고, __NONE__ 을 섞으면 분류 빈 자재도 함께 나온다")
    void filterByCategory() {
        // ① 내 분류 하나만 → 그 자재만.
        JsonNode only = data(get("/masters/materials?catCodes=" + CAT_NEW));
        assertThat(only.size()).isEqualTo(1);
        assertThat(only.get(0).path("id").asLong()).isEqualTo(matWithCat);

        // ② 분류 + __NONE__ → 분류 빈 자재도 함께. 내 자재가 둘 다 들어 있다.
        JsonNode withNone = data(get("/masters/materials?catCodes=" + CAT_NEW + "&catCodes=__NONE__"));
        List<Long> ids = new ArrayList<>();
        withNone.forEach(r -> ids.add(r.path("id").asLong()));
        assertThat(ids).contains(matWithCat, matNoCat);
        assertThat(ids).doesNotContain(matCommon);   // 공통은 __NONE__ 이 아니다

        // ③ 미지정이면 전부 — 세 자재가 다 들어 있다.
        JsonNode all = data(get("/masters/materials?keyword=" + SFX));
        List<Long> allIds = new ArrayList<>();
        all.forEach(r -> allIds.add(r.path("id").asLong()));
        assertThat(allIds).contains(matWithCat, matCommon, matNoCat);
    }

    @Test
    @DisplayName("수정은 세 갈래 — 안 보내면 그대로, 빈 문자열이면 지운다")
    void updateThreeWays() {
        // 안 보내면 그대로 둔다(이름만 바꿔도 분류가 날아가지 않는다).
        put("/masters/materials/" + matWithCat, Map.of(
                "name", "이름만 바꿈" + SFX, "materialType", "EXAM_PAPER"));
        JsonNode kept = data(get("/masters/materials?catCodes=" + CAT_NEW));
        assertThat(kept.size()).as("분류가 유지된다").isEqualTo(1);

        // 빈 문자열이면 지운다.
        Map<String, Object> clear = new HashMap<>();
        clear.put("name", "이름만 바꿈" + SFX);
        clear.put("materialType", "EXAM_PAPER");
        clear.put("catCode", "");
        put("/masters/materials/" + matWithCat, clear);
        JsonNode gone = data(get("/masters/materials?catCodes=" + CAT_NEW));
        assertThat(gone.size()).as("분류가 비워진다").isZero();

        // 되돌려 둔다 — 다른 테스트가 이 분류를 보고 있다.
        put("/masters/materials/" + matWithCat, Map.of(
                "name", "분류있음 시험지" + SFX, "materialType", "EXAM_PAPER", "catCode", CAT_NEW));
    }

    private static int indexOf(JsonNode rows, String catCode) {
        for (int i = 0; i < rows.size(); i++) {
            if (catCode.equals(rows.get(i).path("catCode").asText())) {
                return i;
            }
        }
        return -1;
    }

    private Long product(String code, String name, String catCode, String catName) {
        Map<String, Object> b = new HashMap<>();
        b.put("code", code);
        b.put("name", name);
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("catCode", catCode);
        b.put("catName", catName);
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        return createId("/masters/products", b);
    }
}
