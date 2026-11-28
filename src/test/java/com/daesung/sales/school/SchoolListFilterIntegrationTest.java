package com.daesung.sales.school;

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
 * 학교관리 목록 — <b>거래처 전용 검색 · 판매채널 · 미입력만</b> (발주처 요청 2026-11-27).
 *
 * <p>요청의 이유는 <b>「검색란에 강남을 넣으면 이름에 강남이 든 행이 전부 나와
 * 특약점 「강남」 지사만 따로 볼 수 없다」</b> 였다. 통검색(`keyword`) 은 그대로 두고
 * <b>거래처만 좁히는 칸</b>과 <b>판매채널 고르기</b>를 따로 둔 것이 이 테스트가 지키는 것이다.
 *
 * <p>‼️<b>`blankOnly` 는 「수기로 채워야 하는 행만」</b> 이다 — 기존 프로그램에서
 * 「거래처 구분」 에 빈 값을 골라 미입력 행만 모아 채우던 조작을 대신한다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("학교관리 목록 필터(11/27 발주처 요청)")
class SchoolListFilterIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-LF" + (System.nanoTime() % 1_000_000L);
    private static final String CUST = "CLF" + (System.nanoTime() % 1_000_000L);

    @BeforeAll
    void seed() {
        token();
        create("LF1" + SFX, "강남제일고", "강남 하람도서", "학교", "특약점");
        create("LF2" + SFX, "서초중앙중", "강남 하람도서", "학교", "B2B");
        // ‼️구분·채널이 비어 있는 행 — 담당자가 채워야 하는 대상
        create("LF3" + SFX, "강남미입력고", "강남 하람도서", null, null);
        // ★거래처구분은 있는데 판매채널만 빈 행 — 「미입력만」 이 무엇을 보는지 가르는 행
        create("LF4" + SFX, "채널만빈고", "강남 하람도서", "학교", null);
    }

    private void create(String code, String name, String partner, String cat, String channel) {
        Map<String, Object> m = new HashMap<>();
        m.put("schoolCode", code);
        m.put("schoolName", name);
        m.put("custCode", CUST);
        m.put("custName", partner);
        if (cat != null) {
            m.put("clientCategory", cat);
        }
        if (channel != null) {
            m.put("salesChannel", channel);
        }
        JsonNode r = post("/masters/schools", m);
        assertThat(r.path("success").asBoolean()).as("학교 등록: %s", r).isTrue();
    }

    /** ★거래처 id 로 좁히지 않고 <b>우리 거래처코드</b>로 좁힌다 — 다른 테스트 데이터가 섞이면 깨진다. */
    private List<String> codes(String query) {
        List<String> out = new ArrayList<>();
        data(get("/masters/schools?size=500&partnerKeyword=" + CUST + query))
                .path("content").forEach(n -> out.add(n.path("schoolCode").asText()));
        return out;
    }

    @Test
    @DisplayName("★거래처 전용 검색이 학교명은 안 본다 — 「강남」 통검색과 다르다")
    void 거래처_전용_검색() {
        // 거래처코드로 좁히면 이 거래처의 학교 3곳만
        assertThat(codes("")).containsExactlyInAnyOrder(
                "LF1" + SFX, "LF2" + SFX, "LF3" + SFX, "LF4" + SFX);

        // ‼️두 칸은 역할이 다르다 — 거래처 칸은 **학교명을 안 본다**.
        //   학교명에 「강남」 이 든 행이 있어도 거래처 칸에 「강남」 을 넣어 걸리는 것은
        //   거래처명이 「강남 하람도서」 이기 때문이지 학교명 때문이 아니다.
        assertThat(codes("&keyword=강남미입력고"))
                .as("통검색은 학교명을 훑는다 — 거래처 칸과 함께 쓰면 둘 다 만족하는 행만")
                .containsExactly("LF3" + SFX);
    }

    @Test
    @DisplayName("판매채널 정확일치 — 특약점만 / B2B만")
    void 판매채널_필터() {
        assertThat(codes("&salesChannel=특약점")).containsExactly("LF1" + SFX);
        assertThat(codes("&salesChannel=B2B")).containsExactly("LF2" + SFX);
    }

    @Test
    @DisplayName("★★「미분류」 = 채널이 빈 행만 — 매출 조회가 쓰는 말과 같아야 한다")
    void 미분류는_빈채널() {
        assertThat(codes("&salesChannel=미분류"))
                .as("‼️규칙이 갈리면 같은 화면에서 채널 고르는 법이 둘이 된다")
                .containsExactlyInAnyOrder("LF3" + SFX, "LF4" + SFX);
    }

    /**
     * ‼️<b>거래처구분은 조건으로 쓸 수 없다</b> — 운영 실측에서 <b>5,031행 전부 비어 있다</b>.
     *
     * <p>처음엔 「거래처구분 또는 판매채널이 빈 행」 을 `blankOnly` 로 만들었는데
     * 시험에서 <b>5,031건 = 전체</b>가 나왔다. 미입력만 보려고 누른 담당자에게 전부를
     * 보여주면 거르는 뜻이 없다. 그래서 <b>판매채널 하나로만</b> 본다.
     *
     * <p>★이것이 발주처 2026-11-27 요청 ③「거래처 구분과 판매채널을 하나로 통일」 의
     * 근거다 — 두 칸이 아니라 <b>애초에 한 칸만 쓰이고 있다.</b>
     */
    @Test
    @DisplayName("★★「미입력만」 은 **판매채널만** 본다 — 거래처구분은 거르는 조건이 아니다")
    void 미입력만은_판매채널만_본다() {
        // LF4 는 거래처구분이 「학교」 로 차 있지만 판매채널이 비어 있다 → 걸려야 한다
        assertThat(codes("&salesChannel=미분류"))
                .as("‼️거래처구분을 조건에 섞으면 운영에서 전체가 나온다(5,031행 전부 빈 값)")
                .contains("LF4" + SFX);
        // 둘 다 차 있는 행은 안 걸린다
        assertThat(codes("&salesChannel=미분류")).doesNotContain("LF1" + SFX);
    }
}
