package com.daesung.sales.inventory;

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
 * <b>단품에 직접 붙인 자재</b>가 출고·폐기에서 빠지는가(프론트 작업중 §3 ①② · 2026-11-10).
 *
 * <p>근거 둘:
 * <ul>
 *   <li>발주처 <b>F-37 ①</b> — "회차 도서를 <b>'단품'으로 둔 채</b> 자재 연결, 세트 구성 포함,
 *       세트 조립·해체가 모두 되게 해 주세요"</li>
 *   <li>발주처 <b>F-37 ④⑤</b> — "회차 단독 출고 시 그 회차 <b>자재 낱장이 빠지는지</b>,
 *       회차 단독 재고가 자재 잔여로 표시되는지 확인할 수 있게 해 주세요"</li>
 * </ul>
 * 단품 「자재 연결」 탭의 매칭은 {@code setProduct=그 상품 / roundProduct=null} 로 저장돼
 * {@code findByRoundProductId} 에 걸리지 않았고, 그래서 출고에서 자재가 빠지지 않았다.
 *
 * <p>‼️<b>세트는 제외한다.</b> 세트 자재는 <b>조립 시점</b>에 빠지므로 출고에서 또 깎으면
 * 이중 차감이다. 단품은 조립 없이 바로 나가니 출고가 유일한 차감 지점이다 —
 * 이 구분이 이 테스트의 핵심이다.
 *
 * <p>폐기도 같은 경로를 지난다. 8/31 화면기획 보완요청안이 "<b>폐기는 매출·교사용과 동일하게</b>
 * 소요량에 합산"이고, 출고는 자재를 깎는데 폐기는 안 깎으면 "회차 단독 재고 = 자재 잔여"가
 * 폐기만큼 실제보다 많이 남는다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("단품 직접연결 자재 — 출고·폐기에서 빠진다(F-37 ①④⑤)")
class DirectMaterialConsumeIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-DM" + (System.nanoTime() % 1_000_000L);
    private static final String DATE = "2087-04-10";

    private Long partner;
    private Long warehouse;
    private Long single;        // 단품 + 자재 직접연결
    private Long setProduct;    // 세트 + 자재 직접연결 (출고 때 깎이면 안 된다)
    private Long matSingle;
    private Long matSet;
    private Long supplier;

    @BeforeAll
    void seed() {
        token();
        supplier = createId("/masters/clients",
                Map.of("code", "DMS" + SFX, "name", "인쇄소", "type", "NORMAL"));
        partner = createId("/masters/clients",
                Map.of("code", "DMP" + SFX, "name", "자재검증 거래처", "type", "NORMAL"));
        warehouse = createId("/masters/warehouses",
                Map.of("code", "DMW" + SFX, "name", "물류", "type", "MAIN"));

        single = book("DMA" + SFX, false);
        setProduct = book("DMB" + SFX, true);

        matSingle = createId("/masters/materials", Map.of(
                "code", "DMM1" + SFX, "name", "단품 시험지", "materialType", "EXAM_PAPER"));
        matSet = createId("/masters/materials", Map.of(
                "code", "DMM2" + SFX, "name", "세트 시험지", "materialType", "EXAM_PAPER"));

        // 자재 직접연결(회차 지정 없음) — 1부당 2개
        assertThat(post("/masters/products/" + single + "/materials",
                Map.of("materialId", matSingle, "qtyPerSet", 2)).path("success").asBoolean())
                .as("단품 자재연결").isTrue();
        assertThat(post("/masters/products/" + setProduct + "/materials",
                Map.of("materialId", matSet, "qtyPerSet", 2)).path("success").asBoolean())
                .as("세트 자재연결").isTrue();

        // 자재·도서 입고
        for (Long m : List.of(matSingle, matSet)) {
            assertThat(post("/stock/materials/inbound", Map.of(
                    "processedDate", "2087-01-05", "supplierClientId", supplier,
                    "destinationWarehouseId", warehouse,
                    "items", List.of(Map.of("materialId", m, "qty", 1_000))))
                    .path("success").asBoolean()).as("자재 입고").isTrue();
        }
        // ★**단품은 도서 입고**로 재고를 만든다 — 단품은 조립 대상이 아니라 이 길뿐이다.
        //   (그래서 단품은 자재가 붙어 있어도 도서 입고를 막지 않는다, 발주처 2026-12-01 3-(1))
        assertThat(post("/stock/inbound", Map.of(
                "processedDate", "2087-01-05", "supplierClientId", supplier,
                "destinationWarehouseId", warehouse,
                "items", List.of(Map.of("productId", single, "qty", 500, "unitCost", 1_000))))
                .path("success").asBoolean()).as("단품 도서 입고").isTrue();

        // ★★**세트는 조립으로** 재고를 만든다(F-37 32쪽 — "SET 재고는 조립·해체로만 증감").
        //   ‼️전엔 여기서도 도서 입고를 썼는데, 그 길이 막혔다 —
        //     자재와 도서를 **둘 다** 넣어 재고가 두 벌이 되던 것이 발주처 실사용에서 터졌다
        //     (자재 12종 1,000 + 도서 1,000 + 조립 800 → SET 1,800).
        assertThat(post("/stock/bom", Map.of(
                "processedDate", "2087-01-05", "warehouseId", warehouse,
                "direction", "ASSEMBLE", "parentProductId", setProduct, "workQty", 500))
                .path("success").asBoolean()).as("세트 조립").isTrue();
    }

    private Long book(String code, boolean isSet) {
        Map<String, Object> b = new HashMap<>();
        b.put("code", code);
        b.put("name", code);
        b.put("contentType", "SELF");
        b.put("price", 10_000);
        b.put("catCode", "S2087A01");
        b.put("catName", "자재검증");
        b.put("salesDivision", "교재");
        b.put("taxFree", true);
        b.put("set", isSet);
        return createId("/masters/products", b);
    }

    @Test
    @DisplayName("‼️단품을 출고하면 직접 붙인 자재가 빠진다 — 10부 × 2개 = 20")
    void 단품출고_자재차감() {
        int before = materialQty(matSingle);
        assertThat(post("/sales/entries", Map.of(
                "salesDate", DATE, "partnerId", partner, "warehouseId", warehouse,
                "items", List.of(Map.of("productId", single, "shipmentType", "NORMAL_SHIP",
                        "qty", 10, "unitPrice", 10_000, "supplyRate", 70))))
                .path("success").asBoolean()).isTrue();
        assertThat(materialQty(matSingle))
                .as("단품 직접연결 자재가 출고에서 빠져야 한다(F-37 ④⑤)")
                .isEqualTo(before - 20);
    }

    @Test
    @DisplayName("‼️세트 출고는 자재를 깎지 않는다 — 조립에서 이미 빠졌으므로 이중 차감 방지")
    void 세트출고는_자재불변() {
        int before = materialQty(matSet);
        assertThat(post("/sales/entries", Map.of(
                "salesDate", DATE, "partnerId", partner, "warehouseId", warehouse,
                "items", List.of(Map.of("productId", setProduct, "shipmentType", "NORMAL_SHIP",
                        "qty", 10, "unitPrice", 10_000, "supplyRate", 70))))
                .path("success").asBoolean()).isTrue();
        assertThat(materialQty(matSet))
                .as("세트 자재는 조립 시점에 빠진다 — 출고에서 또 깎으면 이중 차감이다")
                .isEqualTo(before);
    }

    @Test
    @DisplayName("‼️단품을 폐기하면 자재도 빠진다 — 5부 × 2개 = 10")
    void 단품폐기_자재차감() {
        int before = materialQty(matSingle);
        JsonNode res = post("/disposals", Map.of(
                "processedDate", DATE, "warehouseId", warehouse,
                "items", List.of(Map.of("productId", single, "qty", 5, "note", "파손"))));
        assertThat(res.path("success").asBoolean()).as("폐기: %s", res).isTrue();
        assertThat(materialQty(matSingle))
                .as("폐기도 매출·교사용과 동일하게 자재를 소모한다(8/31 화면기획 보완요청안)")
                .isEqualTo(before - 10);
    }

    @Test
    @DisplayName("폐기 전표를 지우면 자재도 돌아온다 — 되돌림이 한쪽만 되면 장부가 어긋난다")
    void 폐기삭제_자재복구() {
        int before = materialQty(matSingle);
        JsonNode res = post("/disposals", Map.of(
                "processedDate", DATE, "warehouseId", warehouse,
                "items", List.of(Map.of("productId", single, "qty", 7, "note", "되돌림 검증"))));
        assertThat(res.path("success").asBoolean()).isTrue();
        String refNo = res.path("data").path("disposalNo").asText();
        assertThat(materialQty(matSingle)).isEqualTo(before - 14);

        JsonNode del = del("/disposals/" + refNo, Map.of("reason", "오입력"));
        assertThat(del.path("success").asBoolean()).as("전표 삭제: %s", del).isTrue();
        assertThat(materialQty(matSingle)).as("자재도 원래대로").isEqualTo(before);
    }

    @Test
    @DisplayName("‼️직접 연결이 **세트 구성회차보다 먼저다** — 둘 다 있으면 직접 연결 값만 깎는다")
    void 직접연결이_세트회차보다_먼저() {
        // 세트를 만들고 그 구성회차로 `single` 을 넣는다. `single` 에는 직접 연결(1부당 2개)이 이미 있다.
        Long setP = book("DMC" + SFX, true);
        Long matSet2 = createId("/masters/materials", Map.of(
                "code", "DMM3" + SFX, "name", "세트쪽 시험지", "materialType", "EXAM_PAPER"));
        // 세트에 '그 회차(single) 전용' 자재를 **5개**로 붙인다 — 직접 연결(2개)과 다른 값이다.
        assertThat(post("/masters/products/" + setP + "/materials",
                Map.of("roundProductId", single, "materialId", matSet2, "qtyPerSet", 5))
                .path("success").asBoolean()).isTrue();

        int beforeDirect = materialQty(matSingle);
        int beforeSet = materialQty(matSet2);
        assertThat(post("/sales/entries", Map.of(
                "salesDate", DATE, "partnerId", partner, "warehouseId", warehouse,
                "items", List.of(Map.of("productId", single, "shipmentType", "NORMAL_SHIP",
                        "qty", 3, "unitPrice", 10_000, "supplyRate", 70))))
                .path("success").asBoolean()).isTrue();

        assertThat(materialQty(matSingle))
                .as("직접 연결이 이긴다 — 3부 × 2개 = 6").isEqualTo(beforeDirect - 6);
        assertThat(materialQty(matSet2))
                .as("‼️세트 구성회차 쪽은 깎이지 않는다(이중 차감 방지)").isEqualTo(beforeSet);
    }

    @Test
    @DisplayName("‼️(12/1 0회차 재현) 자재 입고 전 · 교사용 출고 — 직접 연결 공통 자재가 빠지는가")
    void 재현_자재입고전_교사용출고() {
        Long zero = book("DMZ" + SFX, false);
        Long m = createId("/masters/materials", Map.of(
                "code", "DMZM" + SFX, "name", "0회차 해설지", "materialType", "EXAM_PAPER"));
        assertThat(post("/masters/products/" + zero + "/materials",
                Map.of("materialId", m, "qtyPerSet", 1)).path("success").asBoolean()).isTrue();
        // 자재 입고 없음 — 12/1 운영과 같은 상태
        JsonNode r = post("/sales/entries", Map.of(
                "salesDate", DATE, "partnerId", partner, "warehouseId", warehouse,
                "items", List.of(Map.of("productId", zero, "shipmentType", "TEACHER_USE",
                        "qty", 20, "unitPrice", 10_000, "supplyRate", 70))));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
        System.out.println("REPRO-12/1 material qty after = " + materialQty(m)
                + " / rows=" + data(get("/stock/materials?materialId=" + m + "&warehouseId=" + warehouse)));
        assertThat(materialQty(m)).as("자재 입고 전이어도 -20 으로 빠져야 한다").isEqualTo(-20);
    }

    private int materialQty(Long materialId) {
        JsonNode rows = data(get("/stock/materials?materialId=" + materialId
                + "&warehouseId=" + warehouse));
        return rows.isEmpty() ? 0 : rows.get(0).path("qty").asInt();
    }

    /**
     * ★★<b>자재로 관리하는 세트·회차 도서는 도서 입고를 막는다</b>
     * (발주처 2026-12-01 3-(1), F-37 32쪽 6번 "입고 등록은 자재 단위").
     *
     * <p>‼️<b>막지 않아 실제로 터졌다.</b> 발주처가 같은 물건을 두 번 넣었다 —
     * 자재 12종 × 1,000 <b>그리고</b> 도서 SET·1~4회 × 1,000. 거기에 조립 800 을 더해
     * <b>SET 재고가 1,800</b> 이 됐다(기대 800). 재고 축이 상품과 자재로 갈려 서로를 모른다.
     *
     * <p>‼️<b>단품은 막지 않는다</b> — 조립 대상이 아니라 입고를 막으면 재고를 만들 길이 없다.
     */
    @Test
    @DisplayName("★★자재 연결된 **세트**는 도서 입고 거부 — **단품은 그대로 된다**")
    void 세트_도서입고_차단() {
        // 세트: 자재가 걸려 있으므로 도서 입고가 막힌다
        JsonNode blocked = post("/stock/inbound", Map.of(
                "processedDate", "2087-02-01", "supplierClientId", supplier,
                "destinationWarehouseId", warehouse,
                "items", List.of(Map.of("productId", setProduct, "qty", 10, "unitCost", 1_000))));
        assertThat(blocked.path("success").asBoolean())
                .as("‼️막히지 않으면 자재와 도서가 **두 벌**로 쌓인다: %s", blocked).isFalse();
        assertThat(blocked.path("error").path("code").asText())
                .isEqualTo("BOOK_INBOUND_BLOCKED_BY_MATERIAL");
        assertThat(blocked.path("error").path("message").asText())
                .as("무엇을 해야 하는지 알려 준다").contains("세트 조립/해체");

        // ★★**매입반품은 막지 않는다**(PM 2026-12-01 4번) — 재고를 **줄이는** 처리다.
        //   ‼️막으면 운영에 남은 세트 재고를 정리할 길이 없어진다(폐기·실사와 같은 이유).
        assertThat(post("/stock/inbound", Map.of(
                "processedDate", "2087-02-01", "supplierClientId", supplier,
                "destinationWarehouseId", warehouse, "inboundType", "PURCHASE_RETURN",
                "items", List.of(Map.of("productId", setProduct, "qty", 1, "unitCost", 1_000))))
                .path("success").asBoolean())
                .as("‼️매입반품까지 막으면 세트 재고를 줄일 길이 없다").isTrue();

        // 단품: 자재가 붙어 있어도 도서 입고가 된다 — 다른 길이 없다
        // ‼️**자기 상품을 새로 만든다.** `single` 은 다른 테스트가 **세트의 회차로 등록**해
        //   (「직접 연결이 세트 구성회차보다 먼저다」) 실행 순서에 따라 회차 도서가 된다 —
        //   그걸 쓰면 테스트가 순서에 따라 깨진다.
        Long solo = book("DMS" + SFX, false);
        assertThat(post("/masters/products/" + solo + "/materials",
                Map.of("materialId", matSingle, "qtyPerSet", 2)).path("success").asBoolean())
                .as("단품 자재연결").isTrue();

        JsonNode ok = post("/stock/inbound", Map.of(
                "processedDate", "2087-02-01", "supplierClientId", supplier,
                "destinationWarehouseId", warehouse,
                "items", List.of(Map.of("productId", solo, "qty", 10, "unitCost", 1_000))));
        assertThat(ok.path("success").asBoolean())
                .as("‼️단품까지 막으면 그 재고를 만들 길이 아예 사라진다: %s", ok).isTrue();
    }
}