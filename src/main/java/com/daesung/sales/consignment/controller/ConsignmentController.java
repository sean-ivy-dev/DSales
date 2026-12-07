package com.daesung.sales.consignment.controller;

import com.daesung.sales.common.excel.ExcelExportUtil;
import com.daesung.sales.common.excel.ExcelExportUtil.Col;
import com.daesung.sales.common.response.ApiResponse;
import com.daesung.sales.consignment.dto.ConsignPendingResponse;
import com.daesung.sales.consignment.dto.ConsignReturnRequest;
import com.daesung.sales.consignment.dto.ConsignReturnResponse;
import com.daesung.sales.consignment.dto.ConsignSettleRequest;
import com.daesung.sales.consignment.dto.ConsignSettleResponse;
import com.daesung.sales.consignment.dto.ConsignmentOutRequest;
import com.daesung.sales.consignment.dto.ConsignmentOutResponse;
import com.daesung.sales.consignment.dto.SettlementStatementResponse;
import com.daesung.sales.consignment.service.ConsignmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 위탁관리(로직 B). 실제 경로: /api/v1/consignment. 스펙 §3-2(consign-pending/from-consign) 대응. */
@Tag(name = "위탁관리 · 미결정산", description = "로직 B: 위탁출고(자동이고+미결생성) / 미결조회 / 부분정산(매출확정)")
@RestController
@RequiredArgsConstructor
@RequestMapping("/consignment")
public class ConsignmentController {

    private final ConsignmentService consignmentService;
    private final ExcelExportUtil excel;
    private final com.daesung.sales.common.idempotency.IdempotencyService idempotency;
    private final com.daesung.sales.sale.service.SaleService saleService;

    @Operation(summary = "위탁출고 주문 삭제(발송 전)",
            description = """
                    위탁출고 주문을 **없던 것으로** 만든다 — 이고(물류→위탁)·미결·발송 건을 한 번에.
                    (PM 2026-12-07 · 발주처 12/4 #97764 — 위탁출고는 매출이 없어 매출 수정으로 못 고쳤다)

                    · 대상: `GET /orders` 에서 **`consignment: true`** 인 행의 `orderNo` 를 그대로.
                    · **접수완료·상품준비중에서만** 된다. 발송준비중·발송완료는 400 — 나간 뒤는 위탁 반품.
                    · 정산·반품·정산초안 이력이 **하나라도** 있으면 400(되돌린 것 포함).
                    · 마감된 달은 400(PERIOD_LOCKED).
                    · 재고는 역분개가 아니라 **삭제**다 — 기간 합계에 남지 않는다.
                    · 같은 키에 이관 매출이 남아 있으면 발송 건은 지우지 않는다(`shipmentDeleted=false`).""")
    @DeleteMapping("/orders")
    public ApiResponse<com.daesung.sales.consignment.dto.ConsignOrderDeleteResponse> deleteOrder(
            @Valid @RequestBody com.daesung.sales.consignment.dto.ConsignOrderDeleteRequest req) {
        return ApiResponse.success(consignmentService.deleteConsignOrder(req.orderNo(), req.reason()));
    }

    @Operation(summary = "위탁출고 주문 수정(발송 전) — 지우고 다시 등록",
            description = """
                    위 삭제와 **같은 조건**으로 지운 뒤, `entry` 로 다시 등록한다(한 트랜잭션 —
                    등록이 실패하면 삭제도 없던 일이 된다).

                    · `entry` 는 **`POST /sales/entries` 와 같은 본문**. 품목은 전부 `CONSIGN_SHIP`.
                    · ‼️**위탁출고번호(OUT-)와 주문번호가 새로 나간다** — 거래일·학교를 바꾸면 주문 키도 바뀐다.
                      응답의 새 번호로 화면을 갱신할 것.""")
    @PutMapping("/orders")
    public ApiResponse<com.daesung.sales.sale.dto.SalesEntryResponse> reviseOrder(
            @Valid @RequestBody com.daesung.sales.consignment.dto.ConsignOrderReviseRequest req) {
        return ApiResponse.success(saleService.reviseConsignOrder(req.orderNo(), req.reason(), req.entry()));
    }

    @Operation(summary = "위탁출고 등록",
            description = "물류창고 → 위탁창고 이고(재고 이동) + 미결원장(consignment_out, OPEN) 생성. "
                    + "매출은 발생하지 않음 — 정산 시점에 확정.")
    @PostMapping("/out")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ConsignmentOutResponse> out(@Valid @RequestBody ConsignmentOutRequest req) {
        return ApiResponse.success(consignmentService.consignmentOut(req));
    }

    @Operation(summary = "위탁 미결 조회",
            description = """
                    미결(잔여≠0) 위탁출고 목록. 정산 화면에서 불러온다.

                    ★**거래처를 비우면 전 거래처**를 본다(2026-10-08). 그때 응답의 `partnerId`·`partnerName`은
                    비어 있고, 줄마다 거래처가 실린다 — 특정 거래처의 미결로 읽히면 안 되기 때문이다.

                    ‼️잔여가 **음수**인 건도 보여준다. 초과정산을 경고만 하고 막지 않기로 해서,
                    화면에 보여야 담당자가 고칠 수 있다.""")
    @GetMapping("/pending")
    public ApiResponse<ConsignPendingResponse> pending(
            @Parameter(description = "위탁 거래처 id. **비우면 전체**", example = "1")
            @RequestParam(required = false) Long partnerId,
            @Parameter(description = """
                    학교/학원 코드. 주면 그 **세부거래처 몫만** 본다.
                    근거: 검수피드백 2026-09-30 p.12 "★위탁 미결 매출 확정 시에도
                    **세부거래처별로 나누어 확정**할 수 있어야 합니다★".
                    한 거래처가 여러 학교에 위탁으로 깔아 두면 거래처 단위 목록으로는
                    어느 학교 몫을 확정하는지 고를 수 없다.""",
                    example = "S001")
            @RequestParam(required = false) String schoolCode,
            @Parameter(description = """
                    출고기간 시작(yyyy-MM-dd). 행마다 이미 담겨 있는 `tradeDate`(출고일) 기준으로
                    거른다. 미지정 시 전체(발주처 질의 2026-10-26 ②-④).
                    ‼️출고일이 없는 옛 미결(V62 이전)은 기간을 주면 제외된다.""")
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate fromDate,
            @Parameter(description = "출고기간 종료(yyyy-MM-dd). 미지정 시 전체")
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate toDate) {
        return ApiResponse.success(consignmentService.findPending(partnerId, schoolCode, fromDate, toDate));
    }

    @Operation(summary = "위탁 미결정산",
            description = """
                    위탁 미결을 정산(매출 확정)하거나 반품(재고 복귀)한다. **한 줄에서 둘 다 입력 가능**하다.

                    · **정산수량** → 매출이 확정된다(거래처가 실제 판매분 정산 데이터를 보내온 경우).
                    · **반품수량** → **매출에 영향 없이** 미결 잔여만 줄고 실물재고가 위탁창고에서 물류창고로 돌아온다.
                    · 정산수량 + 반품수량이 미결 잔여를 넘으면 409. **합쳐서** 검사하므로
                      각각은 잔여 이내여도 합이 넘으면 거부된다.
                    · 이미 매출로 확정된 분의 반품(Case 1)은 여기가 아니라 반품입고로 처리한다.

                    근거: 발주처 확정(확인요청서 v1 2번 No.4 · 이슈#43, 2026-07-29)"""
                    + "★초과해도 막지 않는다 — 발주처 확정(2026-08-31 화면9)으로 자동 차단을 걷어냈다. "
                    + "초과분은 응답 warnings[]에 담기고(코드 OVER_SETTLEMENT, 잔여·요청·초과수량 포함) "
                    + "화면이 alert을 띄운 뒤 담당자가 수기로 이어서 처리한다.")
    @PostMapping("/settle")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ConsignSettleResponse> settle(
            @Valid @RequestBody ConsignSettleRequest req,
            @Parameter(description = """
                    요청 1회 처리 키(선택). 같은 키로 다시 부르면 **처음과 똑같은 응답**이 나간다.
                    ‼️확정 중 504·연결끊김이 나면 사용자는 다시 누르는데, 초과정산 차단을 걷어냈기 때문에
                    서버가 막아 주지 않아 매출이 두 번 잡힌다. 화면은 요청마다 새 키를 만들고
                    **재시도에는 같은 키**를 쓰면 된다. 키를 안 보내면 예전처럼 매번 실행된다.""")
            @RequestHeader(name = "Idempotency-Key", required = false) String idemKey,
            java.security.Principal principal) {
        String actor = (principal == null) ? null : principal.getName();
        return ApiResponse.success(idempotency.runOnce(idemKey, "CONSIGN_SETTLE",
                ConsignSettleResponse.class, actor, () -> consignmentService.settle(req)));
    }

    @Operation(summary = "위탁 반품(미정산분)",
            description = "미결(미판매) 잔여를 위탁창고→물류창고로 역-자동이고(재고 복귀) + 미결원장 축소. "
                    + "매출 무관. 반품수량이 미결 잔여 초과 시 409. 판매완료분 반품은 반품입고(/sales/return-inbound).")
    @PostMapping("/return")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ConsignReturnResponse> returnConsignment(@Valid @RequestBody ConsignReturnRequest req) {
        return ApiResponse.success(consignmentService.returnConsignment(req));
    }

    @Operation(summary = "정산내역서 조회",
            description = "기간 내 위탁 부분정산 이력 + 연결 매출금액(공급가·세액·총금액) + 미결원장 현황(총출고/기정산/미결잔여) "
                    + "+ 합계. 위탁 회계기준 '정산 시점 매출'. 기간 미지정 시 올해 1/1~오늘.")
    @GetMapping("/settlement-statement")
    public ApiResponse<SettlementStatementResponse> settlementStatement(
            @Parameter(description = "시작일(yyyy-MM-dd)") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @Parameter(description = "종료일(yyyy-MM-dd)") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @Parameter(description = "거래처 id(미지정=전체)") @RequestParam(required = false) Long partnerId) {
        return ApiResponse.success(consignmentService.settlementStatement(fromDate, toDate, partnerId));
    }

    @Operation(summary = "정산내역서 엑셀 다운로드", description = "위탁정산 이력 + 매출금액 + 미결현황 xlsx.")
    @GetMapping("/settlement-statement/export")
    public ResponseEntity<byte[]> settlementStatementExport(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) Long partnerId) {
        List<Col> cols = List.of(
                new Col("정산일", "settledDate"), new Col("거래처명", "partnerName"),
                new Col("도서코드", "productCode"), new Col("도서명", "productName"),
                new Col("원본출고번호", "sourceOutNo"), new Col("정산수량", "settleQty"), new Col("매출번호", "salesRefNo"),
                new Col("공급가액", "supplyAmount"), new Col("세액", "tax"), new Col("총금액", "totalAmount"),
                new Col("총출고", "totalQty"), new Col("기정산", "settledQtyCum"),
                new Col("미결잔여", "remainingQty"), new Col("상태", "status"));
        byte[] xlsx = excel.toXlsx("정산내역서", cols,
                consignmentService.settlementStatement(fromDate, toDate, partnerId).rows());
        return excel.asDownload(xlsx, "정산내역서.xlsx");
    }

    @Operation(summary = "위탁 반품 되돌리기", description = """
            잘못 넣은 **위탁 반품을 되돌린다**(발주처 2026-12-01).

            ‼️**전까지는 되돌릴 길이 없었다.** 반품수량을 잘못 넣으면 재고와 미결 원장이
            둘 다 움직인 뒤라, 한쪽만 손대면 장부가 갈려 고칠 수가 없었다.

            ### 한 트랜잭션으로 셋을 함께 되돌린다
            · **재고** — 전표번호(`CR-`)로 묶인 이벤트를 역분개. **되돌린 날짜로 새 줄이 남는다**
              (원 줄은 지우지 않는다 — 지우면 왜 움직였는지가 사라진다).
            · **미결 원장** — 총출고 · 반품 · 잔여 · 기정산을 되돌린다.
            · **이력** — 그 행에 「되돌림」 표시만. **행은 남는다.**

            ### ‼️확정매출분(Case1)이 있던 반품이면
            그때 만든 **매출 반품 행은 함께 지워지지 않는다**(마감 · 세무가 걸려 있다).
            응답 `warning` 에 안내가 담기며, 매출은 **[매출 취소]로 따로** 되돌린다.

            ### 거부
            · 이미 되돌린 반품 · **마감된 달**(반품 처리일 기준)""")
    @PostMapping("/returns/{returnNo}/undo")
    public ApiResponse<com.daesung.sales.consignment.dto.ConsignReturnUndoResponse> undoReturn(
            @Parameter(description = "반품 전표번호", example = "CR-20261201-1")
            @PathVariable String returnNo,
            @Parameter(description = "되돌리는 사유(선택). 이력에 남는다")
            @RequestParam(required = false) String reason) {
        return ApiResponse.success(consignmentService.undoReturn(returnNo, reason));
    }

    @Operation(summary = "그 미결의 위탁 반품 이력", description = """
            한 미결에 들어간 **반품을 한 줄씩** 돌려준다(되돌린 것 포함).
            화면이 이 목록에 **[되돌리기] 버튼**을 붙인다 — `canceled` 가 true 면 잠근다.""")
    @GetMapping("/{consignmentOutId}/returns")
    public ApiResponse<java.util.List<com.daesung.sales.consignment.dto.ConsignReturnHistoryRow>>
            returnHistory(
            @Parameter(description = "미결(consignment_out) id", example = "21")
            @PathVariable Long consignmentOutId) {
        return ApiResponse.success(consignmentService.returnHistory(consignmentOutId));
    }

    @Operation(summary = "위탁 반품 이력 — 거래처 · 기간으로", description = """
            **거래처 · 기간**으로 위탁 반품 이력을 찾는다.

            ‼️`GET /consignment/{id}/returns` 는 **미결 id** 가 있어야 하는데,
            미결 목록은 **잔여가 남은 것만** 준다 — **전량 정산·전량 반품으로 닫힌 출고**의
            이력에는 화면이 닿을 길이 없었다(프론트 지적 2026-12-01 ④).
            되돌려야 할 반품이 하필 그런 건일 수 있다.

            ★**되돌린 것도 함께** 나온다 — `canceled` 가 true 면 [되돌리기] 를 잠그면 된다.""")
    @GetMapping("/returns")
    public ApiResponse<java.util.List<com.daesung.sales.consignment.dto.ConsignReturnHistoryRow>>
            returnHistoryByPartner(
            @Parameter(description = "거래처 id(미지정=전체)") @RequestParam(required = false)
            Long partnerId,
            @Parameter(description = "반품 처리일 시작") @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate fromDate,
            @Parameter(description = "반품 처리일 종료") @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate toDate) {
        return ApiResponse.success(
                consignmentService.returnHistoryByPartner(partnerId, fromDate, toDate));
    }
}