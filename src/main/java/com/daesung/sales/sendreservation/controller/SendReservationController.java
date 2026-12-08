package com.daesung.sales.sendreservation.controller;

import com.daesung.sales.common.response.ApiResponse;
import com.daesung.sales.common.dto.PageRequestDto;
import com.daesung.sales.common.response.PageResponse;
import com.daesung.sales.sendreservation.dto.SendReservationCreateRequest;
import com.daesung.sales.sendreservation.dto.SendReservationResponse;
import com.daesung.sales.sendreservation.entity.SendChannel;
import com.daesung.sales.sendreservation.entity.SendReservationStatus;
import com.daesung.sales.sendreservation.service.SendReservationFileService;
import com.daesung.sales.sendreservation.service.SendReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "예약발송", description = """
        이메일·문자를 미리 걸어 두고 **서버가 때 맞춰 보낸다**.

        근거: 연구소 요구 — "PC 가 꺼져 있거나 프로그램이 닫혀 있어도 발송".

        ### 왜 이쪽에 있나
        발송 기능(이메일 SES · 문자 알리고)은 **DSRE2 에 이미 있다.** 새로 만드는 것은
        「PC 가 꺼져 있어도」 하나뿐이고, 그러려면 **늘 켜져 있는 서버**가 필요하다.
        예약 건을 DSRE DB 에 둘 수 없어서(방화벽 · 사본 갱신 때 사라짐) 여기에 둔다.

        ### 누가 건 예약인지
        ‼️기록되는 계정은 **서버가 검증한 신원**이다 — 화면이 적어 보낸 값이 아니다.""")
@RestController
@RequestMapping("/send-reservations")
@RequiredArgsConstructor
public class SendReservationController {

    private final SendReservationService service;
    private final SendReservationFileService fileService;

    @Operation(summary = "★예약 등록", description = """
            발송 화면의 [예약] 버튼.

            ### 등록할 때 걸러내는 것
            보낼 때 가서 틀리면 담당자는 몇 시간 뒤에나 안다. 그래서 여기서 본다.
            · **지난 시각**은 거부 — 넣는 순간 바로 나가 「예약」이 아니게 된다
            · **문자 1000자(2000byte)** 초과 거부
            · 발신번호·발신주소 형식
            · 수신처 형식이 아니거나 겹치는 줄은 **버리지 않고 「건너뜀」으로 남긴다**
              (조용히 사라지면 담당자는 보낸 줄 안다)""")
    @PostMapping
    public ApiResponse<SendReservationResponse> create(
            @Valid @RequestBody SendReservationCreateRequest req) {
        return ApiResponse.success(service.create(req));
    }

    @Operation(summary = "★예약 수정", description = """
            예약 목록의 [수정] — 저장된 예약을 발송 화면으로 불러와 고친 뒤 다시 거는 길.

            ‼️**대기 중일 때만** 된다. 나가는 중이거나 이미 나간 건은 거부한다 —
            고치면 보낸 내용과 기록이 달라진다. 그때는 취소하고 새로 건다.

            ‼️**발송 수단은 바꿀 수 없다**(이메일 ↔ 문자). 길이 제한·첨부 규칙이 달라
            조용히 바꾸면 내용이 잘린다.""")
    @PutMapping("/{id}")
    public ApiResponse<SendReservationResponse> edit(
            @Parameter(description = "예약 id") @PathVariable Long id,
            @Valid @RequestBody SendReservationCreateRequest req) {
        return ApiResponse.success(service.edit(id, req));
    }

    @Operation(summary = "★예약 취소", description = """
            예약 목록의 [취소]. **아직 안 나간 건만** 취소된다.

            ★줄을 지우지 않고 **취소 상태로 남긴다** — 누가 언제 거뒀는지가 남아야 한다.""")
    @DeleteMapping("/{id}")
    public ApiResponse<SendReservationResponse> cancel(
            @Parameter(description = "예약 id") @PathVariable Long id) {
        return ApiResponse.success(service.cancel(id));
    }

    @Operation(summary = "예약 목록", description = """
            예약 목록 화면. 요청안대로 **구분(전체·이메일·문자)** 과 **검색(제목·수신자)** 을 받는다.

            ★수신처는 **싣지 않는다**(건수만). 다 실으면 한 화면이 수천 줄이 된다 —
            수신처별 결과는 상세에서 본다.""")
    @GetMapping
    public ApiResponse<PageResponse<SendReservationResponse>> list(
            @Parameter(description = "발송 수단. 미지정=전체") @RequestParam(required = false)
            SendChannel channel,
            @Parameter(description = "상태. 미지정=전체") @RequestParam(required = false)
            SendReservationStatus status,
            @Parameter(description = "보낼 시각 시작", example = "2026-12-01T00:00:00")
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime fromDate,
            @Parameter(description = "보낼 시각 끝", example = "2026-12-31T23:59:59")
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime toDate,
            @Parameter(description = "제목·수신자(주소·번호·이름)를 함께 훑는다")
            @RequestParam(required = false) String keyword,
            @ParameterObject PageRequestDto page) {

        return ApiResponse.success(PageResponse.of(
                service.search(channel, status, fromDate, toDate, keyword, page.toPageable())));
    }

    @Operation(summary = "★첨부 올리기", description = """
            발송 화면의 첨부 칸. ‼️**기획안에 없던 칸**이라 화면 쪽에 새로 필요하다.

            · **대기 중일 때만** 바꿀 수 있다
            · ‼️**문자는 이미지 1개**만 나간다(알리고 제약) — 두 개째는 거부한다.
              조용히 버리면 담당자는 둘 다 간 줄 안다
            · 파일 하나의 크기 상한은 설정값(기본 20MB)

            ★**내용은 DB 에 담는다.** 배포가 도커라 서버 폴더에 두면 재배포 때 사라지고,
            예약발송은 미래 시각에 보내므로 **첨부 없는 메일이 나간다.**""")
    @PostMapping(value = "/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<SendReservationResponse> addFile(
            @Parameter(description = "예약 id") @PathVariable Long id,
            @RequestPart("file") MultipartFile file) {
        fileService.add(id, file);
        return ApiResponse.success(service.detail(id));
    }

    @Operation(summary = "첨부 지우기", description = "대기 중일 때만 된다.")
    @DeleteMapping("/{id}/files/{fileId}")
    public ApiResponse<SendReservationResponse> removeFile(
            @Parameter(description = "예약 id") @PathVariable Long id,
            @Parameter(description = "첨부 id") @PathVariable Long fileId) {
        fileService.remove(id, fileId);
        return ApiResponse.success(service.detail(id));
    }

    @Operation(summary = "예약 상세 — 수신처별 결과까지", description = """
            상태(대기/발송중/완료/실패/취소)와 **수신처마다 갔는지·왜 안 갔는지**를 돌려준다.

            ‼️시험 서버에서 막힌 줄은 **「시험 서버 차단」** 으로 나온다 — 완료로 보이지 않는다.""")
    @GetMapping("/{id}")
    public ApiResponse<SendReservationResponse> detail(
            @Parameter(description = "예약 id") @PathVariable Long id) {
        return ApiResponse.success(service.detail(id));
    }
}
