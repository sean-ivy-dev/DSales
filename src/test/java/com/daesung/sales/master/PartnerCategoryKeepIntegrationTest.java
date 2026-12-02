package com.daesung.sales.master;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 거래처구분은 <b>안 보내면 그대로 둔다</b>(발주처 A 가안, PM 2026-12-02).
 *
 * <p>‼️거래처 수정은 <b>통째로 덮어쓰는</b> 방식이라, 화면이 그 칸을 안 실어 보내면
 * <b>기존 값이 지워졌다.</b> 특약점이던 거래처가 빈칸이 된 적이 있다(11/30 시험 재현).
 * 구분은 업로드·배치도 건드리지 않는 축이라 <b>이 경로에서만</b> 지워지고 있었다.
 *
 * <p>★<b>지우는 길도 남긴다</b> — 빈 문자열을 보내면 비운다({@code null}=안 보냄과 구분).
 */
@DisplayName("거래처구분 — 안 보내면 유지, 빈 값이면 지움(PM 2026-12-02)")
class PartnerCategoryKeepIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-PC" + (System.nanoTime() % 1_000_000L);

    private Map<String, Object> base(String name) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("type", "NORMAL");
        return m;
    }

    private String categoryOf(Long id) {
        return get("/masters/clients/" + id).path("data").path("clientCategory").asText("");
    }

    @Test
    @DisplayName("★★구분을 **안 보내면 그대로** 남는다 — 특약점이 빈칸이 되면 안 된다")
    void 안보내면_유지() {
        Long id = createId("/masters/clients", Map.of(
                "code", "PCA" + SFX, "name", "구분유지", "type", "NORMAL",
                "clientCategory", "특약점"));
        assertThat(categoryOf(id)).isEqualTo("특약점");

        // 구분 칸을 **안 싣고** 이름만 고친다 — 화면이 하던 그 요청이다
        put("/masters/clients/" + id, base("구분유지2"));

        assertThat(categoryOf(id)).as("‼️비면 기존 값이 날아간 것이다").isEqualTo("특약점");
        assertThat(get("/masters/clients/" + id).path("data").path("name").asText())
                .as("다른 칸은 그대로 덮어쓴다").isEqualTo("구분유지2");
    }

    @Test
    @DisplayName("★**빈 값을 보내면 지운다** — 지우는 길도 있어야 한다")
    void 빈값이면_지움() {
        Long id = createId("/masters/clients", Map.of(
                "code", "PCB" + SFX, "name", "구분삭제", "type", "NORMAL",
                "clientCategory", "특약점"));

        Map<String, Object> req = base("구분삭제");
        req.put("clientCategory", "");
        put("/masters/clients/" + id, req);

        assertThat(categoryOf(id)).as("빈 값을 보냈으면 지워져야 한다").isEmpty();
    }

    @Test
    @DisplayName("★값을 보내면 그 값으로 바뀐다")
    void 값을보내면_바뀜() {
        Long id = createId("/masters/clients", Map.of(
                "code", "PCC" + SFX, "name", "구분변경", "type", "NORMAL",
                "clientCategory", "특약점"));

        Map<String, Object> req = base("구분변경");
        req.put("clientCategory", "B2B");
        put("/masters/clients/" + id, req);

        assertThat(categoryOf(id)).isEqualTo("B2B");
    }
}
