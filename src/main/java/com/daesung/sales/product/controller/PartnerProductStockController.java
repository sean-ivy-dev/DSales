package com.daesung.sales.product.controller;

import com.daesung.sales.common.response.ApiResponse;
import com.daesung.sales.dealer.dto.DealerStockCutoverSettingResponse;
import com.daesung.sales.dealer.dto.DealerStockCutoverSettingUpdateRequest;
import com.daesung.sales.dealer.service.DealerStockService;
import com.daesung.sales.product.dto.PartnerProductStockAdminRow;
import com.daesung.sales.product.dto.PartnerProductStockSeedBulkRequest;
import com.daesung.sales.product.dto.PartnerProductStockSeedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import com.daesung.sales.product.dto.PartnerProductStockDeleteBulkRequest;
import com.daesung.sales.product.dto.PartnerProductStockDeleteResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * [관리자] 특약점 재고현황 이관 베이스라인 시딩. 근거: 11/05 회신 §4.
 *
 * <p>★<b>{@code /dealer-site/stock}과 다른 경로다.</b> 그쪽은 특약점 사이트가 쓰는 경로라
 * {@code X-Dealer-Site-Key}로 인증하고 노출 판정을 건다. 여기는 <b>우리 쪽이 운영 DB에
 * 과거 데이터를 이관</b>할 때만 쓰는 관리자 전용 경로라 일반 JWT 인증을 쓰고, 노출 판정을
 * 보지 않는다(이관되는 값은 지금 노출 설정과 무관한 과거 사실이다).
 */
@Tag(name = "재고현황 · 이관", description = "특약점 재고현황 베이스라인 시딩(관리자 전용)")
@RestController
@RequiredArgsConstructor
@RequestMapping("/masters/partner-product-stock")
public class PartnerProductStockController {

    private final DealerStockService dealerStockService;

    @Operation(summary = "[관리자] 특약점 재고현황 저장 행 전체",
            description = """
                    **지금 저장돼 있는 행 전부**를 거래처 · 도서와 함께 돌려준다.
                    시작값을 넣기 **전 · 후를 숫자로 대조**하는 용도다.

                    ‼️**이 조회가 없었다.** 재고현황을 읽는 길이 **특약점 사이트 전용** 하나뿐이라,
                    거래처는 자기 것을 볼 수 있어도 **관리자가 전체를 볼 수가 없었다**
                    (PM 2026-12-01: 「전 · 후 대조용 관리자 조회를 넣어 주세요」).

                    ★**`stockUpdatedOn` 을 보라.** 값이 있으면 **특약점이 직접 넣은 행**이고,
                    비어 있으면 이관 · 시딩으로만 생긴 행이다.
                    시작값으로 덮기 전에 **특약점이 넣은 행이 있는지** 이 칸으로 가린다.""")
    @GetMapping
    public ApiResponse<java.util.List<PartnerProductStockAdminRow>> list() {
        return ApiResponse.success(dealerStockService.listAllForAdmin());
    }

    @Operation(summary = "재고현황 이관 베이스라인 일괄 시딩",
            description = "DSRE 등 레거시 매입·반품·재고 누적값을 partner_product_stock 이관 "
                    + "시작값으로 일괄 적용한다. 노출 판정을 보지 않는다(관리자 전용).")
    @PostMapping("/seed-baseline")
    public ApiResponse<PartnerProductStockSeedResult> seedBaseline(
            @Valid @RequestBody PartnerProductStockSeedBulkRequest req) {
        return ApiResponse.success(dealerStockService.seedBaselineBulk(req.items()));
    }

    @Operation(summary = "★[관리자] 재고현황 행 일괄 삭제",
            description = """
                    거래처×도서 행을 **실제로 지운다**. PM 확정 2026-12-07 (가)안.

                    ‼️**왜 필요한가** — 시딩(`/seed-baseline`)은 **덮어쓰기만** 한다.
                    이관으로 들어온 행 중 **거래 안 하는 곳 · 폐기 예정 도서를 빼야** 하는데
                    지우는 길이 없었다. 수량을 0 으로 덮으면 **줄이 남아 화면에 계속 보인다**.

                    ★**없는 줄은 오류가 아니다**(`notFound` 로 센다) — 두 번 돌려도 같은 결과다.
                    중간에 끊겨 다시 돌릴 때 앞부분에서 멈추면 안 된다.

                    ★**지운 값을 돌려준다**(`removed`) — 되돌려야 하면 그 값으로 다시 시딩하면
                    원래대로 간다. **지우기 전 숫자를 남기지 않으면 복구할 길이 없다.**

                    ‼️**하드 삭제다.** 재고현황은 거래처가 직접 적는 숫자이고, 논리삭제를 두면
                    그 행이 다시 올라올 때 「살아 있는 행이 둘」이 되는 길이 생긴다.""")
    @DeleteMapping
    public ApiResponse<PartnerProductStockDeleteResult> deleteRows(
            @Valid @RequestBody PartnerProductStockDeleteBulkRequest req) {
        return ApiResponse.success(dealerStockService.deleteRows(req.items()));
    }

    @Operation(summary = "재고현황 매입·반품 자동집계 전환일 조회",
            description = "DB 설정값(V117) — null이면 아직 전환 전(매입·반품이 이관값에서 멈춘 상태).")
    @GetMapping("/cutover-date")
    public ApiResponse<DealerStockCutoverSettingResponse> cutoverDate() {
        return ApiResponse.success(dealerStockService.getCutoverSetting());
    }

    @Operation(summary = "재고현황 매입·반품 자동집계 전환일 변경",
            description = "즉시 적용된다 — 배포·재시작 불필요(11/05 §4). cutoverDate를 null로 "
                    + "보내면 전환을 끄고 이관값에서 멈추는 상태로 되돌린다.")
    @PutMapping("/cutover-date")
    public ApiResponse<DealerStockCutoverSettingResponse> updateCutoverDate(
            @RequestBody DealerStockCutoverSettingUpdateRequest req) {
        return ApiResponse.success(dealerStockService.updateCutoverSetting(req.cutoverDate()));
    }
}
