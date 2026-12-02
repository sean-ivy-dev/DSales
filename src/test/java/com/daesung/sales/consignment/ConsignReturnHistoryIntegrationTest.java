package com.daesung.sales.consignment;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * 위탁 반품 <b>이력 · 반품 줄 · 되돌리기</b> (발주처 2026-12-01).
 *
 * <p>‼️<b>전까지 못 하던 것 둘.</b>
 * <ul>
 *   <li>출고/반품 조회에 <b>반품 줄이 안 나왔다</b> — 반품한 날짜가 어디에도 없었다.</li>
 *   <li>잘못 넣은 반품을 <b>되돌릴 수 없었다</b> — 무엇을 얼마나 넣었는지 기록이 없었다.</li>
 * </ul>
 * 둘 다 원인이 같아(이력 없음) 한 번에 고쳤다. 전표번호 {@code CR-} 가 열쇠다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("위탁 반품 이력 · 반품 줄 · 되돌리기(발주처 2026-12-01)")
class ConsignReturnHistoryIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-CH" + (System.nanoTime() % 1_000_000L);
    /** 다른 테스트의 전역 집계와 겹치지 않는 해. */
    private static final int YEAR = 2061;

    private Long partner;
    private Long product;
    private Long mainWh;
    private Long consignWh;
    private long outId;
    private String returnNo;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients", Map.of("code", "CHS" + SFX, "name", "인쇄", "type", "NORMAL"));
        partner = createId("/masters/clients", Map.of("code", "CHP" + SFX, "name", "위탁처", "type", "NORMAL"));
        mainWh = createId("/masters/warehouses", Map.of("code", "CHW" + SFX, "name", "물류창고", "type", "MAIN"));
        consignWh = createId("/masters/warehouses", Map.of("code", "CHC" + SFX, "name", "위탁창고",
                "type", "CONSIGN", "ownerClientId", partner));
        product = createId("/masters/products", Map.of("code", "CHB" + SFX, "name", "위탁도서",
                "contentType", "SELF", "price", 10000, "supplyRate", 70, "salesDivision", "교재"));

        post("/stock/inbound", Map.of("processedDate", YEAR + "-03-01", "supplierClientId", sup,
                "destinationWarehouseId", mainWh,
                "items", List.of(Map.of("productId", product, "unitCost", 3000, "qty", 500))));
        post("/consignment/out", Map.of("processedDate", YEAR + "-03-05",
                "partnerId", partner, "fromWarehouseId", mainWh, "toWarehouseId", consignWh,
                "items", List.of(Map.of("productId", product, "qty", 100))));
        outId = pending().path("consignmentOutId").asLong();
    }

    private JsonNode pending() {
        return data(get("/consignment/pending?partnerId=" + partner)).path("items").get(0);
    }

    private int balance(Long warehouseId) {
        JsonNode rows = data(get("/stock/ledger?productId=" + product
                + "&warehouseId=" + warehouseId + "&page=0&size=10"));
        JsonNode list = rows.has("content") ? rows.path("content") : rows;
        for (JsonNode r : list) {
            if (r.path("warehouseId").asLong() == warehouseId) {
                return r.path("closing").asInt();
            }
        }
        return 0;
    }

    @Test
    @Order(1)
    @DisplayName("★반품을 넣으면 **전표번호(CR-)가 붙은 이력 한 행**이 남는다")
    void 이력이_남는다() {
        JsonNode r = post("/consignment/return", Map.of("processedDate", YEAR + "-04-10",
                "items", List.of(Map.of("consignmentOutId", outId, "returnQty", 30,
                        "memo", "되돌리기 시험"))));
        assertThat(r.path("success").asBoolean()).as("반품 등록: %s", r).isTrue();

        JsonNode hist = data(get("/consignment/" + outId + "/returns"));
        assertThat(hist).as("‼️이력이 비어 있으면 되돌릴 수도, 조회에 낼 수도 없다").hasSize(1);

        JsonNode h = hist.get(0);
        returnNo = h.path("returnNo").asText();
        assertThat(returnNo).as("전표번호는 CR- 로 시작한다").startsWith("CR-" + YEAR + "0410-");
        assertThat(h.path("returnQty").asInt()).isEqualTo(30);
        assertThat(h.path("case2Qty").asInt()).as("미결 잔여가 100이라 전부 Case2").isEqualTo(30);
        assertThat(h.path("case1Qty").asInt()).isZero();
        assertThat(h.path("canceled").asBoolean()).isFalse();
        assertThat(h.path("createdBy").asText()).as("등록자가 남는다").isNotBlank();

        // ‼️**거래처·기간 목록에 「어느 출고·어느 도서」가 있어야 한다**(PM 2026-12-02 ②) —
        //   여러 출고가 섞이는 목록인데 그 칸이 없어 「무엇을 반품했나」를 알 수 없었다.
        JsonNode byPartner = data(get("/consignment/returns?partnerId=" + partner
                + "&fromDate=" + YEAR + "-01-01&toDate=" + YEAR + "-12-31"));
        assertThat(byPartner).as("거래처·기간 목록에 나온다").hasSize(1);
        JsonNode b = byPartner.get(0);
        assertThat(b.path("sourceOutNo").asText()).as("원 위탁출고번호(OUT-)").startsWith("OUT-");
        assertThat(b.path("consignmentOutId").asLong()).isEqualTo(outId);
        assertThat(b.path("productCode").asText()).isEqualTo("CHB" + SFX);
        assertThat(b.path("productName").asText()).isEqualTo("위탁도서");
        assertThat(b.path("partnerCode").asText()).isEqualTo("CHP" + SFX);
        assertThat(b.path("partnerName").asText()).isEqualTo("위탁처");
    }

    @Test
    @Order(2)
    @DisplayName("★★출고/반품 조회에 **반품 줄이 따로** 나온다 — 거래일자는 **반품 처리일**")
    void 반품줄이_나온다() {
        JsonNode d = data(get("/sales?shippedOnly=true&partnerIds=" + partner
                + "&fromDate=" + YEAR + "-01-01&toDate=" + YEAR + "-12-31&page=0&size=50"));
        JsonNode rows = d.path("content");

        JsonNode out = null;
        JsonNode ret = null;
        for (JsonNode x : rows) {
            if ("위탁출고".equals(x.path("shipmentTypeName").asText())) {
                out = x;
            } else if (x.path("salesNo").asText().startsWith("CR-")) {
                ret = x;
            }
        }
        assertThat(out).as("원 출고 줄").isNotNull();
        assertThat(ret).as("‼️반품 줄이 없으면 발주처가 반품을 조회에서 볼 수 없다").isNotNull();

        assertThat(out.path("qty").asInt()).as("원 출고는 **100 그대로**(실제로 나간 수량)").isEqualTo(100);
        // ★반품은 응답에서 **음수**로 내려간다(10/27 피드백 §3-2) — 다른 반품 줄과 같은 모양이다.
        //   화면이 합계를 직접 더할 수 있게 서버가 부호를 맞춰 준다.
        assertThat(ret.path("qty").asInt()).as("반품 줄은 음수 수량(기존 반품 줄과 같은 규칙)")
                .isEqualTo(-30);
        assertThat(ret.path("salesDate").asText())
                .as("‼️거래일자는 **반품 처리일**이다 — 원 출고일(03-05)이 아니다")
                .isEqualTo(YEAR + "-04-10");
        assertThat(ret.path("warehouseName").asText()).as("출발지 = 위탁창고").contains("위탁창고");
        assertThat(ret.path("supplyAmount").asLong()).as("위탁은 정산 시점에 매출 — 금액 0").isZero();
    }

    @Test
    @Order(3)
    @DisplayName("★★되돌리면 **재고와 미결 원장이 함께** 제자리로 간다")
    void 되돌리면_둘다_돌아온다() {
        int mainBefore = balance(mainWh);
        int consignBefore = balance(consignWh);
        JsonNode pBefore = pending();

        JsonNode u = post("/consignment/returns/" + returnNo + "/undo?reason=시험", Map.of());
        assertThat(u.path("success").asBoolean()).as("되돌리기: %s", u).isTrue();

        JsonNode d = u.path("data");
        assertThat(d.path("returnQty").asInt()).isEqualTo(30);
        assertThat(d.path("reversedTxnCount").asInt())
                .as("위탁창고·물류창고 두 줄이 되돌아간다").isEqualTo(2);

        // 재고 — 반품으로 물류창고가 +30 됐던 것이 되돌아간다
        assertThat(balance(mainWh)).as("물류창고가 제자리로").isEqualTo(mainBefore - 30);
        assertThat(balance(consignWh)).as("위탁창고가 제자리로").isEqualTo(consignBefore + 30);

        // 미결 원장
        JsonNode pAfter = pending();
        assertThat(pAfter.path("returnedQty").asInt())
                .as("반품 누적이 되돌아간다").isEqualTo(pBefore.path("returnedQty").asInt() - 30);
        assertThat(pAfter.path("remainingQty").asInt())
                .as("미결 잔여가 되돌아간다").isEqualTo(pBefore.path("remainingQty").asInt() + 30);
        assertThat(pAfter.path("totalQty").asInt())
                .as("총출고가 되돌아간다").isEqualTo(pBefore.path("totalQty").asInt() + 30);
    }

    @Test
    @Order(4)
    @DisplayName("‼️되돌린 반품은 **조회에서 빠지고**, **두 번 되돌릴 수 없다**")
    void 되돌린뒤() {
        JsonNode d = data(get("/sales?shippedOnly=true&partnerIds=" + partner
                + "&fromDate=" + YEAR + "-01-01&toDate=" + YEAR + "-12-31&page=0&size=50"));
        for (JsonNode x : d.path("content")) {
            assertThat(x.path("salesNo").asText())
                    .as("‼️없던 일이 된 반품이 조회에 남으면 안 된다").doesNotStartWith("CR-");
        }

        // 이력 행은 남는다 — 되돌린 사실도 기록이다
        JsonNode hist = data(get("/consignment/" + outId + "/returns"));
        assertThat(hist).as("행은 지우지 않는다").hasSize(1);
        assertThat(hist.get(0).path("canceled").asBoolean()).isTrue();
        assertThat(hist.get(0).path("canceledBy").asText()).isNotBlank();

        int status = postStatus("/consignment/returns/" + returnNo + "/undo", Map.of());
        assertThat(status).as("‼️두 번 되돌리면 재고가 두 번 움직인다").isEqualTo(400);
    }

    private int postStatus(String path, Object body) {
        return exchangeRaw(org.springframework.http.HttpMethod.POST, path, body, token(), null)
                .getStatusCode().value();
    }
}
