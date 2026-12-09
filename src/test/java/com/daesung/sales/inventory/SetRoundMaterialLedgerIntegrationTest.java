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
 * 제품수불부 — SET 아래 회차를 <b>과목마다 한 줄 · 자재 기준</b>으로(PM 2026-12-08 11번).
 *
 * <p>발주처 예시: 시험지 8,500 입고 → 올인원 SET 5,500 조립 → 과목별 잔여 3,000.
 * 운영 올인원 SET 은 다섯 과목이 <b>전부 회차 0</b>이라 화면에 「미지정」 한 줄 0 으로 뭉쳤다.
 * 회차 도서는 자기 입출고가 없어(자재에서 나온다) 도서 줄로 세면 늘 0 이다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("수불부 SET 아래 과목별 자재 기준 · 회차 단독 도서 자재 잔여 (PM 12/8 11번)")
class SetRoundMaterialLedgerIntegrationTest extends IntegrationTestSupport {

    private static final String SFX = "-RM" + (System.nanoTime() % 1_000_000L);
    private static final String YEAR = "2088";

    private Long set;
    private Long kor;
    private Long math;
    private Long single;
    private Long wh;

    @BeforeAll
    void seed() {
        token();
        Long sup = createId("/masters/clients", Map.of("code", "RMS" + SFX, "name", "인쇄", "type", "NORMAL"));
        wh = createId("/masters/warehouses", Map.of("code", "RMW" + SFX, "name", "물류", "type", "MAIN"));
        kor = book("RMK" + SFX, "국어 0회차", false);
        math = book("RMM" + SFX, "수학 0회차", false);
        set = book("RMSET" + SFX, "올인원 SET", false);
        // 운영과 같은 모양 — 두 과목 모두 회차 0
        assertThat(put("/masters/products/" + set + "/bom", Map.of("components", List.of(
                Map.of("childProductId", kor, "ratio", 1, "round", 0),
                Map.of("childProductId", math, "ratio", 1, "round", 0)))).path("success").asBoolean()).isTrue();
        Long korPaper = material("RMKP", "EXAM_PAPER");
        Long mathPaper = material("RMMP", "EXAM_PAPER");
        link(set, korPaper, kor);
        link(set, mathPaper, math);
        for (Long m : List.of(korPaper, mathPaper)) {
            assertThat(post("/stock/materials/inbound", Map.of("processedDate", YEAR + "-01-05",
                    "supplierClientId", sup, "destinationWarehouseId", wh,
                    "items", List.of(Map.of("materialId", m, "qty", 8500)))).path("success").asBoolean()).isTrue();
        }
        assertThat(post("/stock/bom", Map.of("processedDate", YEAR + "-01-10", "warehouseId", wh,
                "direction", "ASSEMBLE", "parentProductId", set, "workQty", 5500))
                .path("success").asBoolean()).as("조립").isTrue();

        // 회차 단독 도서(SET 없음) — 시험지 3,800 · 교사용 20부 출고
        single = book("RMD" + SFX, "D.CODE 0회차", false);
        Long dPaper = material("RMDP", "EXAM_PAPER");
        assertThat(post("/masters/products/" + single + "/materials",
                Map.of("materialId", dPaper, "qtyPerSet", 1)).path("success").asBoolean()).isTrue();
        post("/stock/materials/inbound", Map.of("processedDate", YEAR + "-01-05", "supplierClientId", sup,
                "destinationWarehouseId", wh, "items", List.of(Map.of("materialId", dPaper, "qty", 3800))));
        Long partner = createId("/masters/clients", Map.of("code", "RMP" + SFX, "name", "거래처", "type", "NORMAL"));
        assertThat(post("/sales/entries", Map.of("salesDate", YEAR + "-02-01", "partnerId", partner,
                "warehouseId", wh, "items", List.of(Map.of("productId", single, "shipmentType", "TEACHER_USE",
                        "qty", 20, "unitPrice", 10000, "supplyRate", 70)))).path("success").asBoolean()).isTrue();
    }

    private Long book(String code, String name, boolean isSet) {
        Map<String, Object> b = new HashMap<>();
        b.put("code", code);
        b.put("name", name);
        b.put("contentType", "SELF");
        b.put("price", 10000);
        b.put("catCode", "S" + YEAR + "A");
        b.put("catName", "회차자재분류");
        b.put("salesDivision", "교재");
        b.put("set", isSet);
        return createId("/masters/products", b);
    }

    private Long material(String code, String type) {
        return createId("/masters/materials", Map.of("code", code + SFX, "name", code, "materialType", type));
    }

    private void link(Long setId, Long materialId, Long roundId) {
        JsonNode r = post("/masters/products/" + setId + "/materials",
                Map.of("materialId", materialId, "qtyPerSet", 1, "roundProductId", roundId));
        assertThat(r.path("success").asBoolean()).as("%s", r).isTrue();
    }

    @Test
    @DisplayName("★SET 아래 과목마다 한 줄 — 회차가 전부 0 이어도 뭉치지 않고, 시험지 8,500 · 조립 −5,500 · 잔여 3,000")
    void 과목별_자재기준() {
        JsonNode d = data(get("/stock/ledger/rounds?setProductId=" + set
                + "&fromDate=" + YEAR + "-01-01&toDate=" + YEAR + "-12-31"));
        JsonNode rounds = d.path("rounds");
        assertThat(rounds).as("%s", d).hasSize(2);
        for (JsonNode r : rounds) {
            assertThat(r.path("roundProductName").asText()).isIn("국어 0회차", "수학 0회차");
            assertThat(r.path("materialInbound").asLong()).as("%s", r).isEqualTo(8500);
            assertThat(r.path("materialAssembled").asLong()).isEqualTo(-5500);
            assertThat(r.path("materialClosing").asLong()).isEqualTo(3000);
            assertThat(r.path("standaloneQty").asLong()).isEqualTo(3000);
        }
        assertThat(rounds.get(0).path("roundProductId").asLong())
                .as("과목 둘이 서로 다른 줄").isNotEqualTo(rounds.get(1).path("roundProductId").asLong());
    }

    @Test
    @DisplayName("★회차 단독 도서 — 수불부 줄에 자재 잔여(3,800 − 20 = 3,780)가 보인다 · 다른 도서는 null")
    void 회차단독_자재잔여() {
        JsonNode rows = data(get("/stock/ledger?fromDate=" + YEAR + "-01-01&toDate=" + YEAR + "-12-31"
                + "&catCodes=S" + YEAR + "A")).path("content");
        boolean found = false;
        for (JsonNode r : rows) {
            if (r.path("productId").asLong() == single) {
                found = true;
                assertThat(r.path("materialRemaining").asLong()).as("%s", r).isEqualTo(3780);
            } else if (r.path("productId").asLong() == set) {
                assertThat(r.has("materialRemaining")).as("칸은 늘 있다").isTrue();
                assertThat(r.path("materialRemaining").isNull()).as("세트는 null: %s", r).isTrue();
            }
        }
        assertThat(found).as("%s", rows).isTrue();
    }
}
