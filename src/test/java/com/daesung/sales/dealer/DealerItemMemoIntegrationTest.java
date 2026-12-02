package com.daesung.sales.dealer;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * 특약점 신청의 <b>상품별 메모</b>(박희원 과장님 요청 2026-12-02).
 *
 * <p>매출 [신규 주문 등록] 품목엔 「비고」가 <b>있었지만</b> 특약점 신청 품목엔 없었다 —
 * 건 단위 메모 하나뿐이라 「1반용」처럼 품목마다 다른 지시를 담을 수 없었다.
 *
 * <p>★<b>상품별 메모가 건 메모를 이긴다</b> — 품목마다 지시가 다를 때 쓰는 칸이라
 * 건 메모로 덮으면 그 뜻이 사라진다. 품목 메모가 없으면 건 메모를 쓴다(전과 같은 동작).
 *
 * <p>★검증은 <b>자기 거래처로 범위를 좁힌다</b>(조회가 전역이다).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("특약점 신청 상품별 메모(PM 2026-12-02)")
class DealerItemMemoIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-IM" + (System.nanoTime() % 1_000_000L);
    private static final int YEAR = 2087;
    /** 테스트 설정이 심는 특약점 키. */
    private static final String KEY = DEALER_SITE_KEY;

    private Long partner;
    private Long warehouse;
    private String codeA;
    private String codeB;

    @BeforeAll
    void seed() {
        token();
        partner = createId("/masters/clients", Map.of(
                "code", "IMP" + SFX, "name", "메모검증특약점" + SFX,
                "clientCategory", "특약점", "type", "NORMAL"));
        // ‼️특약점 주문은 **설정이 가리키는 창고**(daesung.dealer-site.warehouse-code)로만 나간다 —
        //   내 창고를 새로 만들어도 쓰이지 않는다. 다른 테스트가 먼저 만들어 뒀을 수 있어 찾아 쓴다.
        warehouse = findOrCreateDealerWarehouse();
        codeA = "IMA" + SFX;
        codeB = "IMB" + SFX;
        product(codeA, "메모검증 교재갑");
        product(codeB, "메모검증 교재을");
        // 특약점에 보이도록 대분류 노출을 켠다 — 이게 없으면 접수가 거부된다.
        put("/masters/partner-supply-rates/" + partner + "/TEXTBOOK", Map.of(
                "supplyRate", 75, "discountAmount", 0, "webVisible", true, "useYn", true));
    }

    @Test
    @DisplayName("품목마다 메모를 받고, 매출·작업요청서·특약점 조회에 그대로 보인다")
    void perItemMemo() {
        Map<String, Object> a = new HashMap<>();
        a.put("productCode", codeA);
        a.put("qty", 10);
        a.put("memo", "1반용 — 교사용 라벨 따로");
        Map<String, Object> b = new HashMap<>();
        b.put("productCode", codeB);
        b.put("qty", 5);
        // ‼️메모를 안 보낸 품목 — **건 메모**가 들어가야 한다(전과 같은 동작).

        JsonNode r = postAsDealerSite("/dealer-site/orders", Map.of(
                "partnerCode", "IMP" + SFX,
                "orderDate", YEAR + "-05-10",
                "memo", "건 단위 메모",
                "items", List.of(a, b)), KEY);
        assertThat(r.path("success").asBoolean()).as("접수: %s", r).isTrue();

        // ① 매출 조회에 품목 메모가 그대로 실린다.
        JsonNode sales = data(get("/sales?fromDate=" + YEAR + "-05-10&toDate=" + YEAR
                + "-05-10&partnerIds=" + partner + "&page=0&size=50"));
        Map<String, String> memoByCode = new HashMap<>();
        sales.path("content").forEach(x ->
                memoByCode.put(x.path("productCode").asText(), x.path("memo").asText("")));
        assertThat(memoByCode.get(codeA)).as("★품목 메모가 건 메모를 이긴다")
                .isEqualTo("1반용 — 교사용 라벨 따로");
        assertThat(memoByCode.get(codeB)).as("품목 메모가 없으면 건 메모를 쓴다")
                .isEqualTo("건 단위 메모");

        // ② 특약점 조회 품목 줄에도 온다 — 자기가 적은 메모를 자기 화면에서 봐야 한다.
        JsonNode orders = data(getAsDealerSite("/dealer-site/orders?partnerCode=IMP" + SFX
                + "&fromDate=" + YEAR + "-05-01&toDate=" + YEAR + "-05-31", KEY));
        JsonNode rows = orders.path("content");
        assertThat(rows).isNotEmpty();
        Map<String, String> lineMemo = new HashMap<>();
        rows.forEach(o -> o.path("lines").forEach(l ->
                lineMemo.put(l.path("productCode").asText(), l.path("memo").asText(""))));
        assertThat(lineMemo.get(codeA)).as("‼️특약점 조회 품목 줄에 메모가 와야 한다")
                .isEqualTo("1반용 — 교사용 라벨 따로");
        assertThat(lineMemo.get(codeB)).isEqualTo("건 단위 메모");
    }

    @Test
    @DisplayName("★수정(PUT) 때 안 보낸 품목 메모를 이어받는다 — 담당자·배송지는 전에도 남았다")
    void putKeepsUnsentFields() {
        // ① 담당자·배송지·품목 메모를 담아 접수한다.
        Map<String, Object> item = new HashMap<>();
        item.put("productCode", codeA);
        item.put("qty", 10);
        item.put("memo", "원래 메모 — 1반용");
        JsonNode r = postAsDealerSite("/dealer-site/orders", Map.of(
                "partnerCode", "IMP" + SFX,
                "orderDate", YEAR + "-06-10",
                "receiverName", "원래담당자", "receiverPhone", "010-1111-2222",
                "zipCode", "06236", "address", "서울 강남구 테헤란로 1",
                "items", List.of(item)), KEY);
        assertThat(r.path("success").asBoolean()).as("접수: %s", r).isTrue();
        String orderNo = data(r).path("entryNo").asText();
        assertThat(orderNo).isNotBlank();

        // ② ‼️**수량만** 보내 수정한다 — 사이트가 실제로 그렇게 보낸다.
        JsonNode u = putAsDealerSite("/dealer-site/orders/" + orderNo, Map.of(
                "partnerCode", "IMP" + SFX,
                "items", List.of(Map.of("productCode", codeA, "qty", 20))), KEY);
        assertThat(u.path("success").asBoolean()).as("수정: %s", u).isTrue();

        // ③ 수량은 바뀌고, **메모·담당자·배송지는 그대로** 있어야 한다.
        JsonNode orders = data(getAsDealerSite("/dealer-site/orders?partnerCode=IMP" + SFX
                + "&fromDate=" + YEAR + "-06-01&toDate=" + YEAR + "-06-30", KEY));
        JsonNode o = null;
        for (JsonNode x : orders.path("content")) {
            if (orderNo.equals(x.path("orderNo").asText())) {
                o = x;
            }
        }
        assertThat(o).as("그 주문이 보인다").isNotNull();
        assertThat(o.path("totalQty").asLong()).as("수량은 바뀐다").isEqualTo(20);
        assertThat(o.path("receiverName").asText()).as("‼️담당자가 날아가면 안 된다")
                .isEqualTo("원래담당자");
        assertThat(o.path("receiverPhone").asText()).isEqualTo("010-1111-2222");
        assertThat(o.path("zipCode").asText()).as("‼️배송지가 날아가면 안 된다").isEqualTo("06236");
        assertThat(o.path("address").asText()).isEqualTo("서울 강남구 테헤란로 1");
        assertThat(o.path("lines").get(0).path("memo").asText())
                .as("‼️품목 메모가 날아가면 안 된다").isEqualTo("원래 메모 — 1반용");

        // ④ ‼️**빈 문자열의 뜻이 칸마다 다르다** — 실측으로 고정한다.
        //    품목 메모: "" 로 **지워진다**.
        //    담당자: "" 를 보내도 **안 지워진다** — 작업요청서의 그 칸은
        //            `Shipment#fillDeliveryIfBlank` 가 **비어 있을 때만** 채우기 때문이다.
        //    (지우는 길이 필요하면 별건이다 — 지금 규칙을 사실대로 적어 둔다.)
        JsonNode u2 = putAsDealerSite("/dealer-site/orders/" + orderNo, Map.of(
                "partnerCode", "IMP" + SFX, "receiverName", "",
                "items", List.of(Map.of("productCode", codeA, "qty", 20, "memo", ""))), KEY);
        assertThat(u2.path("success").asBoolean()).as("수정2: %s", u2).isTrue();
        JsonNode after = data(getAsDealerSite("/dealer-site/orders?partnerCode=IMP" + SFX
                + "&fromDate=" + YEAR + "-06-01&toDate=" + YEAR + "-06-30", KEY));
        for (JsonNode x : after.path("content")) {
            if (orderNo.equals(x.path("orderNo").asText())) {
                assertThat(x.path("receiverName").asText(""))
                        .as("‼️담당자는 빈 문자열로 **안 지워진다**(비어 있을 때만 채우는 칸)")
                        .isEqualTo("원래담당자");
                assertThat(x.path("lines").get(0).path("memo").asText(""))
                        .as("품목 메모는 빈 문자열로 지워진다").isEmpty();
                // 배송지는 안 보냈으니 **그대로** 남아 있다.
                assertThat(x.path("zipCode").asText()).isEqualTo("06236");
            }
        }
    }

    @Test
    @DisplayName("1,000자를 넘기면 400 — 전엔 검증이 없어 500 이 났다")
    void tooLongMemoIsBadRequest() {
        Map<String, Object> item = new HashMap<>();
        item.put("productCode", codeA);
        item.put("qty", 1);
        item.put("memo", "가".repeat(1001));
        JsonNode r = postAsDealerSite("/dealer-site/orders", Map.of(
                "partnerCode", "IMP" + SFX,
                "orderDate", YEAR + "-05-11",
                "items", List.of(item)), KEY);
        assertThat(r.path("success").asBoolean()).as("거부돼야 한다: %s", r).isFalse();
        assertThat(r.path("error").path("code").asText())
                .as("길이 검증은 INVALID_INPUT(400) 이어야 한다 — 전엔 500 이 났다")
                .isEqualTo("INVALID_INPUT");
    }

    private Long findOrCreateDealerWarehouse() {
        for (JsonNode w : data(get("/masters/warehouses?keyword=" + DEALER_WAREHOUSE_CODE))
                .path("content")) {
            if (DEALER_WAREHOUSE_CODE.equals(w.path("code").asText())) {
                return w.path("id").asLong();
            }
        }
        return createId("/masters/warehouses", Map.of(
                "code", DEALER_WAREHOUSE_CODE, "name", "특약점주문 물류창고", "type", "MAIN"));
    }

    private void product(String code, String name) {
        Map<String, Object> b = new HashMap<>();
        b.put("code", code);
        b.put("name", name);
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("supplyRate", 75);
        b.put("catCode", "A" + YEAR + "A01");
        b.put("catName", "메모검증분류");
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        b.put("webVisible", true);
        createId("/masters/products", b);
    }
}
