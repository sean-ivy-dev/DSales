package com.daesung.sales.sale;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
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
 * 마감 후 [취소] — <b>레거시 「반대 기록」 방식</b>(발주처 2026-12-01 (가) 확정).
 *
 * <p>‼️<b>전까지는 원 행을 껐다.</b> 그러면 <b>마감된 달 숫자가 소급해서 바뀌어</b>
 * 마감 후 취소를 막아 둘 수밖에 없었는데, 화면 안내문·프론트 기준안은
 * 「마감 후에도 [취소]를 쓰라」고 말하고 있었다 — <b>세 군데가 서로 다른 말을 했다.</b>
 *
 * <p>레거시가 답이었다({@code UC_TabPages_IC.vb:1109}) — 별도 취소 행을 INSERT 하고
 * 거래일자는 담당자가 고른다. <b>이관도 이미 그 방식</b>이라(운영 「취소」 행 1,236건)
 * 새 규칙이 아니라 <b>맞추는 것</b>이다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("마감 후 취소 — 반대 기록 방식(발주처 2026-12-01)")
class CancelAfterCloseIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-CC" + (System.nanoTime() % 1_000_000L);
    /** 다른 테스트의 전역 집계와 겹치지 않는 해. */
    private static final int YEAR = 2063;

    private Long partner;
    private Long book;
    private Long wh;
    private long saleId;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients", Map.of("code", "CCS" + SFX, "name", "인쇄", "type", "NORMAL"));
        partner = createId("/masters/clients", Map.of("code", "CCP" + SFX, "name", "취소거래처", "type", "NORMAL"));
        wh = createId("/masters/warehouses", Map.of("code", "CCW" + SFX, "name", "물류", "type", "MAIN"));
        book = createId("/masters/products", Map.of("code", "CCB" + SFX, "name", "취소도서",
                "contentType", "SELF", "price", 10_000, "supplyRate", 70, "salesDivision", "교재"));
        post("/stock/inbound", Map.of("processedDate", YEAR + "-01-05", "supplierClientId", sup,
                "destinationWarehouseId", wh,
                "items", List.of(Map.of("productId", book, "unitCost", 5_000, "qty", 100))));

        // 3월 매출 10부 = 70,000
        JsonNode e = post("/sales/entries", Map.of("salesDate", YEAR + "-03-10",
                "partnerId", partner, "warehouseId", wh,
                "items", List.of(Map.of("productId", book, "qty", 10,
                        "unitPrice", 10_000, "supplyRate", 70, "shipmentType", "NORMAL_SHIP"))));
        assertThat(e.path("success").asBoolean()).as("매출 등록: %s", e).isTrue();
        saleId = idOfSale(e.path("data").path("items").get(0).path("salesNo").asText());
    }

    /** 등록 응답에는 id 가 없다(매출번호만) — 조회로 id 를 찾는다. */
    private long idOfSale(String salesNo) {
        JsonNode d = data(get("/sales?partnerIds=" + partner + "&keyword=" + salesNo
                + "&page=0&size=10"));
        for (JsonNode x : d.path("content")) {
            if (salesNo.equals(x.path("salesNo").asText())) {
                return x.path("id").asLong();
            }
        }
        throw new IllegalStateException("매출을 찾지 못했다: " + salesNo);
    }

    private long netOf(int year, int month) {
        String from = String.format("%d-%02d-01", year, month);
        String to = String.format("%d-%02d-28", year, month);
        JsonNode d = data(get("/sales?partnerIds=" + partner
                + "&fromDate=" + from + "&toDate=" + to + "&page=0&size=100"));
        long sum = 0;
        for (JsonNode x : d.path("content")) {
            sum += x.path("supplyAmount").asLong();
        }
        return sum;
    }

    @Test
    @Order(1)
    @DisplayName("★★마감된 달 매출도 **열린 달 날짜로 취소**된다 — 그게 이 방식의 전부다")
    void 마감후_취소된다() {
        post("/closing/periods/lock", Map.of("year", YEAR, "month", 3, "memo", "취소 시험 마감"));

        JsonNode c = post("/sales/" + saleId + "/cancel?reason=오입력&cancelDate=" + YEAR + "-05-20",
                Map.of());
        assertThat(c.path("success").asBoolean())
                .as("‼️막히면 (가)가 적용되지 않은 것이다: %s", c).isTrue();

        post("/closing/periods/unlock", Map.of("year", YEAR, "month", 3, "memo", "정리"));
    }

    @Test
    @Order(2)
    @DisplayName("★★**마감된 3월 숫자는 그대로**, 취소는 **5월에 음수**로 들어간다")
    void 마감달_숫자는_안바뀐다() {
        assertThat(netOf(YEAR, 3))
                .as("‼️3월이 0 이 되면 마감 숫자가 소급해서 바뀐 것이다(옛 방식)")
                .isEqualTo(70_000L);
        assertThat(netOf(YEAR, 5))
                .as("취소는 **취소한 달**에 음수로 들어간다").isEqualTo(-70_000L);
    }

    @Test
    @Order(3)
    @DisplayName("★취소 행은 **이관분과 같은 모양** — 회계구분 매출 · 출고유형 취소 · 음수")
    void 이관분과_같은모양() {
        JsonNode d = data(get("/sales?partnerIds=" + partner
                + "&fromDate=" + YEAR + "-05-01&toDate=" + YEAR + "-05-31&page=0&size=10"));
        JsonNode row = d.path("content").get(0);

        assertThat(row.path("shipmentType").asText()).as("출고유형 = 취소").isEqualTo("CANCEL");
        assertThat(row.path("salesCategory").asText())
                .as("‼️회계구분은 **매출 그대로**다. 반품으로 보내면 집계가 부호를 또 뒤집는다")
                .isEqualTo("SALE");
        assertThat(row.path("qty").asInt()).as("수량 음수").isEqualTo(-10);
        assertThat(row.path("supplyAmount").asLong()).as("금액 음수").isEqualTo(-70_000L);
        assertThat(row.path("sourceOutNo").asText()).as("원 매출을 역추적할 수 있다").isNotBlank();
    }

    @Test
    @Order(4)
    @DisplayName("★원 행은 **집계에 남고**, 화면에만 「취소됨」으로 보인다")
    void 원행은_남는다() {
        JsonNode d = data(get("/sales?partnerIds=" + partner
                + "&fromDate=" + YEAR + "-03-01&toDate=" + YEAR + "-03-31&page=0&size=10"));
        JsonNode row = d.path("content").get(0);

        assertThat(row.path("supplyAmount").asLong())
                .as("‼️집계에서 빼면 음수 취소 행과 **이중으로 차감**된다").isEqualTo(70_000L);
        // ‼️**`canceled` 는 켜지 않는다**(프론트 지적 2026-12-01 ②).
        //   그 칸은 화면이 **「합계에서 빼라」**는 뜻으로 쓴다 — 켜면 원 줄이 합계에서 빠지는데
        //   음수 취소 줄까지 더해져 **취소 금액이 두 번 빠진다.**
        //   「취소됨」 표시는 **`canceledByNo`** 로 한다.
        assertThat(row.path("canceled").asBoolean())
                .as("‼️켜면 화면이 이 줄을 합계에서 빼 **이중 차감**이 된다").isFalse();
        assertThat(row.path("canceledByNo").asText())
                .as("화면은 이 칸으로 「취소됨」을 보인다").startsWith("I-");
    }

    @Test
    @Order(5)
    @DisplayName("‼️**원 거래일보다 앞선 날짜**는 거부 · **두 번 취소**도 거부")
    void 거부규칙() {
        JsonNode e = post("/sales/entries", Map.of("salesDate", YEAR + "-06-10",
                "partnerId", partner, "warehouseId", wh,
                "items", List.of(Map.of("productId", book, "qty", 5,
                        "unitPrice", 10_000, "supplyRate", 70, "shipmentType", "NORMAL_SHIP"))));
        long id2 = idOfSale(e.path("data").path("items").get(0).path("salesNo").asText());

        JsonNode bad = post("/sales/" + id2 + "/cancel?cancelDate=" + YEAR + "-06-01", Map.of());
        assertThat(bad.path("success").asBoolean())
                .as("‼️팔기 전에 취소한 것이 되면 안 된다").isFalse();
        assertThat(bad.path("error").path("message").asText()).contains("앞설 수 없습니다");

        assertThat(post("/sales/" + id2 + "/cancel?cancelDate=" + YEAR + "-06-15", Map.of())
                .path("success").asBoolean()).isTrue();
        assertThat(post("/sales/" + id2 + "/cancel?cancelDate=" + YEAR + "-06-20", Map.of())
                .path("success").asBoolean()).as("두 번 취소는 거부").isFalse();
    }
}
