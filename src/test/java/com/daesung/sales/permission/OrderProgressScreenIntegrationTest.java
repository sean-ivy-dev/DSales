package com.daesung.sales.permission;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

/**
 * [선택 건 상태변경]만 물류에 연다(발주처 2026-12-01 승인, V138).
 *
 * <p>‼️물류가 2027 주문을 「상품준비중」으로 넘겨야 작업요청서에 올라온다. 그런데 그 동작이
 * {@code 주문조회/출고등록} 칸({@code /orders/**})에 있어, 그 칸을 열면 <b>셋이 함께</b> 열린다 —
 * [선택 건 상태변경](필요) · <b>[주문 삭제]</b> · <b>DSRE 사본 상태 변경</b>.
 * 뒤의 둘은 열 생각이 없었다. 그래서 그 동작 하나만 별도 칸으로 뗐다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("주문 상태변경 칸 — 물류만 열고 나머지는 닫힌 채(발주처 2026-12-01)")
class OrderProgressScreenIntegrationTest extends IntegrationTestSupport {

    private static final String PW = "Pw123456!";
    private static final String SFX = "ops" + (System.nanoTime() % 1_000_000L);
    private String logis;

    @BeforeAll
    void seed() throws Exception {
        token();
        exchangeRaw(HttpMethod.POST, "/auth/users", Map.of(
                "username", "logis-" + SFX, "password", PW,
                "name", "상태변경물류" + SFX, "role", "LOGISTICS"), token(), null);
        ResponseEntity<String> r = exchangeRaw(HttpMethod.POST, "/auth/login",
                Map.of("username", "logis-" + SFX, "password", PW), null, null);
        logis = om.readTree(r.getBody()).path("data").path("accessToken").asText();
    }

    private int status(HttpMethod m, String path, Object body) {
        return exchangeRaw(m, path, body, logis, null).getStatusCode().value();
    }

    @Test
    @DisplayName("★★물류가 **[선택 건 상태변경]을 통과**한다 — 403 이면 작업요청서에 못 올린다")
    void 물류는_상태변경_가능() {
        // 권한만 본다 — 없는 주문이라 400/200 이 나오면 통과한 것이다
        assertThat(status(HttpMethod.POST, "/orders/progress-state",
                Map.of("orderNos", List.of("E-19000101-1"), "toState", "PREPARING")))
                .as("‼️403 이면 V138 칸이 안 먹은 것이다").isNotEqualTo(403);
    }

    @Test
    @DisplayName("‼️**주문 삭제와 DSRE 사본 상태 변경은 그대로 닫혀 있다** — 함께 열리면 안 된다")
    void 나머지는_닫혀있다() {
        assertThat(status(HttpMethod.DELETE, "/orders/entries/E-19000101-1", null))
                .as("물류에 주문 삭제를 연 적이 없다").isEqualTo(403);
        assertThat(status(HttpMethod.POST, "/orders/state",
                Map.of("reqCds", List.of(1), "toState", "SHIPPED")))
                .as("DSRE 사본 상태 변경도 닫힌 채다").isEqualTo(403);
    }

    @Test
    @DisplayName("★관리자·영업은 종전 그대로 — 새 칸을 만들면서 낮추지 않았다")
    void 다른_역할은_그대로() {
        JsonNode rows = data(get("/permissions/screens"));
        JsonNode target = null;
        for (JsonNode x : rows) {
            if ("ORDER_PROGRESS".equals(x.path("code").asText())) {
                target = x;
            }
        }
        assertThat(target).as("V138 이 화면을 만들었어야 한다").isNotNull();
        for (JsonNode role : target.path("roles")) {
            String r = role.path("role").asText();
            String p = role.path("permission").asText();
            if ("ADMIN".equals(r) || "SALES".equals(r) || "LOGISTICS".equals(r)) {
                assertThat(p).as("%s 는 쓰기", r).isEqualTo("WRITE");
            }
            if ("FINANCE".equals(r)) {
                assertThat(p).as("재무는 종전과 같이 비노출").isEqualTo("NONE");
            }
        }
    }

    @Test
    @DisplayName("★★물류가 **거래명세서 미리보기**를 연다 — 403 이면 작업요청서에서 못 띄운다")
    void 물류는_거래명세서_조회() {
        // ‼️전엔 `매출/출고반품조회` 칸(물류 없음)으로 떨어져 403 이었다(V139 로 전용 칸 분리).
        //   발주처가 출고/반품 조회를 **금액까지** 물류에 보이기로 했으므로 같은 기준이다.
        assertThat(status(HttpMethod.GET,
                "/sales/transaction-statement?fromDate=2026-12-01&toDate=2026-12-01", null))
                .as("‼️403 이면 V139 칸이 안 먹은 것이다").isNotEqualTo(403);
        assertThat(status(HttpMethod.GET,
                "/sales/transaction-statement/schools?fromDate=2026-12-01&toDate=2026-12-01", null))
                .as("학교 목록도 같은 칸이다").isNotEqualTo(403);
    }

    @Test
    @DisplayName("‼️**통합 매출 조회는 그대로 닫힌 채** — 거래명세서를 열었다고 매출이 열리면 안 된다")
    void 매출조회는_여전히_닫힘() {
        assertThat(status(HttpMethod.GET, "/sales?page=0&size=1", null))
                .as("물류에 매출 조회를 연 적이 없다").isEqualTo(403);
    }
}