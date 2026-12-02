package com.daesung.sales.logistics.controller;

import com.daesung.sales.common.response.ApiResponse;
import com.daesung.sales.logistics.service.LogisRateHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 물류비 단가 <b>수정 이력 조회</b>. 9번 ② — 발주처 2026-12-02 확정.
 *
 * <p>‼️<b>왜 별도 컨트롤러인가</b> — {@code LogisticsController} 는
 * {@code @ConditionalOnProperty(daesung.dsre.enabled=true)} 라 <b>DSRE 가 꺼진 환경에서는
 * 빈이 아예 안 올라간다.</b> 거기에 이력 조회를 두면 DSRE 를 끈 서버에서 이력을 볼 수 없다.
 *
 * <p>이력은 <b>우리 매출 DB</b> 에 있고 DSRE 와 무관하므로 조건 없이 열어 둔다.
 * 단가를 <b>읽어야 하는</b> 사본 갱신 전·후 처리({@code /rates/replica-*})만
 * {@code LogisticsController} 에 남는다 — 그쪽은 DSRE 게이트웨이가 필요하다.
 */
@RestController
@RequestMapping("/logistics-costs/rates")
@RequiredArgsConstructor
@Tag(name = "물류비 단가 이력", description = "단가가 언제·누가·무엇을 얼마에서 얼마로 바꿨는지(9번 ②)")
public class LogisRateHistoryController {

    private final LogisRateHistoryService logisRateHistoryService;

    @Operation(summary = "★단가 수정 이력 — 시행코드 한 줄",
            description = """
                    그 시행코드의 단가가 **언제 · 누가 · 무엇을 얼마에서 얼마로** 바꿨는지(시간 역순).
                    화면 단가 줄의 **[이력]** 버튼이 쓴다. 9번 ② — 발주처 2026-12-02 확정.

                    ‼️**전에는 바뀌기 전 값이 어디에도 안 남았다** — 단가는 DSRE2 에 제자리
                    UPDATE 되고 DSRE2 에는 이력 표가 없다. 그래서 「시행코드 1006 · 3566 이
                    왜 달라졌나」를 되짚을 수가 없었다.

                    ‼️**바뀐 칸만** 줄이 생긴다(일곱 칸을 매번 다 남기면 읽을 수 없다).
                    ‼️**이력이 생긴 시점 이후의 수정만** 남는다 — 지난 수정분은 되살릴 수 없다.

                    `source` 가 **`REPLICA_REFRESH`(사본 갱신)** 인 줄은 담당자가 바꾼 것이
                    **아니다** — 사본을 갈아끼워 값이 되돌아간 것을 전·후 비교로 메운 줄이다.""")
    @GetMapping("/{dtlCd}/history")
    public ApiResponse<java.util.List<com.daesung.sales.logistics.dto.LogisRateHistoryRow>>
            rateHistory(
            @Parameter(description = "시행코드(DTL_CD). 0=회수단가", example = "3566")
            @PathVariable int dtlCd) {
        return ApiResponse.success(logisRateHistoryService.ofDtlCd(dtlCd));
    }

    @Operation(summary = "단가 수정 이력 — 목록(기간·출처·묶음)",
            description = """
                    기간·시행코드·출처·묶음번호로 좁혀 보는 이력 목록. 9번 ②.

                    ‼️페이징은 **서버(SQL)** 에서 한다 — 일괄 반영 한 번에 수백 줄이 생기므로
                    화면에서 걸러내면 총 건수·페이지 수가 틀어진다.""")
    @GetMapping("/history")
    public ApiResponse<com.daesung.sales.common.response.PageResponse<
            com.daesung.sales.logistics.dto.LogisRateHistoryRow>> rateHistoryList(
            @Parameter(description = "시작일(미지정이면 전부)")
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso =
                    org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate fromDate,
            @Parameter(description = "종료일(미지정이면 전부)")
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso =
                    org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate toDate,
            @Parameter(description = "시행코드") @RequestParam(required = false) Integer dtlCd,
            @Parameter(description = """
                    출처 — MANUAL · BULK · WORK_TYPE · RETURN_RATE · **REPLICA_REFRESH**""")
            @RequestParam(required = false) String source,
            @Parameter(description = "묶음 번호(일괄 한 묶음만 펼쳐 볼 때)")
            @RequestParam(required = false) String batchNo,
            @org.springdoc.core.annotations.ParameterObject
            com.daesung.sales.common.dto.PageRequestDto page) {
        return ApiResponse.success(com.daesung.sales.common.response.PageResponse.of(
                logisRateHistoryService.search(fromDate, toDate, dtlCd, source, batchNo,
                        page.toPageable())));
    }

    @Operation(summary = "단가 수정 이력 — 일괄 묶음 요약",
            description = """
                    「2026-11-23 일괄 반영(312줄)」로 **접어 보이게** 하는 값. 9번 ②.

                    ‼️일괄 반영 한 번에 수백 줄이 생겨, 이 요약이 없으면 이력 목록이
                    일괄분으로 뒤덮여 개별 수정이 묻힌다. 묶음을 펼칠 때는
                    `GET /rates/history?batchNo=...` 를 쓴다.""")
    @GetMapping("/history/batches")
    public ApiResponse<java.util.List<com.daesung.sales.logistics.dto.LogisRateBatchRow>>
            rateHistoryBatches(
            @Parameter(description = "시작일") @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso =
                    org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate fromDate,
            @Parameter(description = "종료일") @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso =
                    org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate toDate) {
        return ApiResponse.success(logisRateHistoryService.batches(fromDate, toDate));
    }
}
