package com.daesung.sales.logistics.dto;

import com.daesung.sales.logistics.entity.DeliveryType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/**
 * 작업요청서 1건 = 발송 건 + 그 안에 담을 도서 목록.
 *
 * <p>작업결과가 "다 됐나"를 보는 요약이라면, 작업요청서는 물류에게 <b>"무엇을 몇 개 넣어라"</b>를
 * 지시하는 목록이다(레거시 작업요청서.vb가 도서코드·수량·정가·공급률까지 뽑는다).
 */
@Schema(name = "WorkOrderResponse", description = "작업요청서(발송 건 + 도서 지시 목록)")
public record WorkOrderResponse(
        @Schema(description = "발송 건 id") Long id,
        @Schema(description = """
                주문번호(매출등록 묶음번호 `E-…`). 한 주문이 발송 여럿으로 갈려도 같은 값이다.
                ‼️V103 전 등록분·이관분은 비어 있다.""")
        String entryNo,
        @Schema(description = """
                진행상태 코드(A 접수완료 / G 상품검수 / S 상품준비중 /
                W 발송준비중 / D 발송완료 / C 삭제). 이 **발송 건** 하나의 상태다 —
                주문 단위 상태는 주문조회(`GET /orders`)가 준다.""")
        String progressState,
        @Schema(description = "진행상태 명칭") String progressStateName,
        @Schema(description = "분류") String tradeClass,
        @Schema(description = "거래일자") LocalDate tradeDate,
        @Schema(description = """
                거래순번 — 그 거래처의 그 날 **몇 번째 주문**인가(10/27 명세 §3-6·§8-2, 1부터).
                한 주문이 학교·분류 때문에 발송 여러 건으로 갈려도 **번호는 하나**다.""")
        int tradeSeq,
        @Schema(description = "거래처코드") String partnerCode,
        @Schema(description = "거래처명") String partnerName,
        @Schema(description = "학교코드") String schoolCode,
        @Schema(description = "학교명") String schoolName,
        @Schema(description = """
                삭제 여부(9/27 회의 항목 20 ②). **목록에서 지우지 않고 표시만 한다** —
                레거시가 취소선+회색으로 남긴다(작업요청서.vb:768). 숨기면 '취소된 건'과
                '원래 없던 건'이 구분되지 않아 담당자가 같은 발송을 다시 만든다.
                ‼️출력·확인·발송 처리에서는 빠진다.""")
        boolean deleted,

        @Schema(description = """
                이 발송 건에 묶인 **신청번호(DSRE reqCd)** 목록(2026-10-01 추가).
                발송완료·발송취소(`POST /orders/state`)가 신청번호로 동작해서, 이게 없으면
                작업요청서 화면에서 상태를 바꿀 수 없었다.
                ★같은 날 같은 학교로 두 주문이 들어오면 물류는 한 번에 싸서 보내므로 **여럿일 수 있다**.
                주문을 거치지 않고 수기로 등록한 매출만 있는 발송 건은 **빈 목록**이다.""")
        List<Integer> reqCds,

        @Schema(description = "출력 여부") boolean printed,
        @Schema(description = "확인 여부(출력 다음 단계). ⚠️레거시 '완료'와는 다른 축이다") boolean acknowledged,
        @Schema(description = "확인 처리자") String acknowledgedBy,
        @Schema(description = "박스 수") int boxCount,
        @Schema(description = "발송일") LocalDate sentDate,
        @Schema(description = "발송메모") String sendMemo,
        @Schema(description = "발송구분 코드(COURIER/FREIGHT). 미지정이면 null") DeliveryType deliveryType,
        @Schema(description = "발송구분 명칭(택배/화물)") String deliveryTypeName,
        @Schema(description = "수령인 — 정본 26p \"'택배' 선택 시 담당자 정보가 노출\"") String receiverName,
        @Schema(description = "수령인 연락처") String receiverPhone,
        @Schema(description = "수령인 이메일") String receiverEmail,
        @Schema(description = """
                배송지 우편번호 — 특약점팀 요청 2026-11-03 §2. 주문별로 저장된 값이다
                (거래처·학교 마스터 주소가 아니다).""") String zipCode,
        @Schema(description = "배송지 주소 — 이 주소로 나간다") String address,
        @Schema(description = "택배사") String courierName,
        @Schema(description = """
                송장번호 — **1번 박스**의 것(기존 화면 호환용).
                박스가 여럿이면 `trackings` 를 본다.""")
        String trackingNo,
        @Schema(description = """
                **박스별 송장**(10/27 명세 §8-3 "송장번호는 박스 수만큼 여러 개").
                박스 번호 순으로 돌아온다. 비어 있으면 아직 송장이 없다.""")
        List<Tracking> trackings,
        @Schema(description = "총 수량") long totalQty,

        @Schema(description = """
                ★**이 발송이 마지막으로 바뀐 시각**(PM 승인 2026-11-26).

                ‼️발송은 상태가 조용히 바뀐다 — 발송일이 채워지거나 지워지고, 출력됐다 취소되고,
                지워졌다 되살아난다. 그런데 **언제 바뀌었는지 볼 자리가 없었다.**
                11/23에 드린 641건 목록이 사흘 만에 654건이 됐을 때
                **무엇이 언제 움직였는지 답할 수 없었다.**

                거래일자(`tradeDate`)·발송일(`sentDate`)과 **다르다** — 저 둘은 업무 날짜이고
                이것은 **자료가 손대진 시각**이다. 12/10 차이분 점검에도 이 축으로 본다.""")
        java.time.LocalDateTime updatedAt,

        @Schema(description = "마지막으로 바꾼 사람(로그인 사용자명)")
        String updatedBy,

        @Schema(description = "도서별 지시 목록") List<Line> lines
) {
    /** 박스 한 줄의 송장. */
    @Schema(name = "WorkOrderTracking")
    public record Tracking(
            @Schema(description = "박스 번호(1부터)", example = "1") int boxNo,
            @Schema(description = "택배사", example = "CJ대한통운") String courierName,
            @Schema(description = "송장번호", example = "123456789012") String trackingNo
    ) {
    }

    /**
     * ‼️<b>null 칸도 내린다</b>(이 레코드만) — 메모가 없는 줄에서 칸이 빠지면 화면이
     * 「메모 칸이 없다」로 읽는다(자재 분류에서 실제로 그랬다, 2026-12-03).
     * 바깥 {@link WorkOrderResponse} 는 전역 {@code NON_NULL} 그대로다.
     */
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
    @Schema(name = "WorkOrderLine")
    public record Line(
            @Schema(description = "분류코드") String catCode,
            @Schema(description = """
                    세부구분 — 특약점팀 요청 2026-11-03 §4. 사이트 화면 표시가
                    「세부구분 / 분류명 / 도서명」이다.""") String salesDivision,
            @Schema(description = "분류명") String catName,
            @Schema(description = "도서코드") String productCode,
            @Schema(description = "도서명") String productName,
            @Schema(description = "회차") Integer bookRound,
            @Schema(description = "정가") Integer unitPrice,
            @Schema(description = "공급률(%)") Integer supplyRate,
            @Schema(description = "수량") long qty,
            @Schema(description = "금액(공급가)") long amount,
            @Schema(description = """
                    메모(비고). 매출 [신규 주문 등록] 품목의 「비고」이고,
                    **특약점 신청의 「상품별 메모」도 이 칸으로 온다**(PM 2026-12-02).
                    ‼️메모가 다르면 **줄이 갈린다** — 같은 도서라도 「1반용」·「2반용」처럼
                    지시가 다르면 한 줄로 합치면 안 된다. 최대 1,000자.""")
            String memo,
            @Schema(description = """
                    **위탁출고 줄인지.** 위탁출고는 매출 줄이 없고(정산 때 매출이 선다 — 정본 2탭 1015행)
                    미결 원장에서 온 줄이라 금액이 0 이고 매출 수정 경로로 고칠 수 없다.""")
            boolean consignment
    ) {
    }
}
