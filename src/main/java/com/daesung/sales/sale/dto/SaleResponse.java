package com.daesung.sales.sale.dto;

import com.daesung.sales.product.entity.MajorCategory;
import com.daesung.sales.product.entity.SalesDivision;
import com.daesung.sales.sale.entity.Sale;
import io.swagger.v3.oas.annotations.media.Schema;
import com.daesung.sales.sale.entity.SalesType;
import com.daesung.sales.salestype.entity.SalesCategory;
import com.daesung.sales.salestype.entity.ShipmentType;
import com.daesung.sales.salestype.entity.TradeClass;
import java.time.LocalDate;

/** 매출 상세/조회 응답 DTO. 통합매출조회(12p) 컬럼 전부 노출. */
public record SaleResponse(
        Long id,
        String salesNo,
        LocalDate salesDate,
        Long partnerId,
        String partnerCode,       // 거래처코드
        String partnerName,       // 거래처명2(합쳐진 풀네임)
        String partnerCityName,   // 도시명
        String partnerName1,      // 거래처명1(상호만)
        String region,            // 지역(12p)
        String clientCategory,    // 거래처구분(12p)
        String schoolCode,        // 학교코드(12p 학교구분명)
        String schoolName,        // 학교/학원명

        @Schema(description = """
                학교/학원 구분(SCHOOL·HAKWON). **학교 마스터에서 붙인다** —
                매출 원장엔 코드·이름만 있고 구분이 없었다(2026-09-18 지적).
                ‼️마스터에 없는 학교코드면 null 이다. 조인을 느슨하게 둬 매출이 사라지지 않게 한다.""")
        String schoolType,
        @Schema(description = "학교/학원 구분명(학교·학원)") String schoolTypeName,

        String grade,             // 학년(12p, 상품 마스터 속성)
        String catCode,           // 분류코드(12p). ‼️대분류와 다른 축이다 — 아래 majorCategory 참고
        String catName,           // 분류명
        @Schema(description = """
                세부구분(구 '매출구분'). 발주처 회신 2026-08-20으로 명칭이 바뀌었다 —
                7p·12p에서 '대분류' 컬럼으로 표기하던 값이 실제로는 이것이다.""")
        String salesDivision,
        @Schema(description = "세부구분 명칭") String salesDivisionName,
        @Schema(description = "대분류 코드(집계 기준). 세부구분 마스터에서 파생, 미지정은 null")
        MajorCategory majorCategory,
        @Schema(description = "대분류 명칭(모의고사·교재 …)") String majorCategoryName,
        Long productId,
        String productCode,       // 도서코드
        String productName,       // 도서명
        Integer bookRound,        // 회차(12p)
        SalesType salesType,
        ShipmentType shipmentType,
        @Schema(description = """
                출고유형 명칭(정상출고/위탁출고/증정용/교사용/반품/취소).
                ★코드(enum)와 한글을 <b>둘 다</b> 준다 — 화면마다 라벨표를 만들면 언젠가 갈린다.
                실제로 엑셀에 `NORMAL_SHIP`이 그대로 찍히고 있었다(2026-09-17 지적).""")
        String shipmentTypeName,
        @Schema(description = """
                거래분류 코드(표준 4축 중 첫째). 매출 원장에서는 SALES/FREE/RETURN만 나온다 —
                INBOUND(입고)·DISPOSE(폐기)는 재고 원장의 거래다.
                **구분(상세)에서 파생**되며 따로 저장하지 않는다(두 값이 어긋날 여지를 두지 않는다).""")
        TradeClass tradeClass,
        @Schema(description = "거래분류 명칭(매출/무상/반품)") String tradeClassName,
        @Schema(description = "구분(상세) — 회계구분 SALE/FREE/RETURN") SalesCategory salesCategory,
        Integer unitPrice,
        Integer supplyRate,
        @Schema(description = """
                적용된 권당 할인액(34p). 값이 있으면 공급가액 = (정가−할인액)×수량이고
                공급률은 금액에 쓰이지 않았다는 뜻이다.""")
        Integer discountAmount,
        int qty,
        Long supplyAmount,
        Long tax,
        Long totalAmount,
        @Schema(description = """
                ‼️**옛 방식으로 취소된 줄**(원 행을 끄는 방식). **합계에서 빼야 한다.**
                ★**새 방식(반대 기록)에서는 켜지지 않는다** — 새 방식은 `canceledByNo` 로 표시하고,
                원 줄은 **집계에 그대로 남는다**(음수 취소 줄이 상계하므로).
                → 화면에 「취소됨」을 보일 때는 **두 칸을 같이**, **합계에서 뺄 때는 이 칸만**.
                (프론트 확인 2026-12-01 ② — 둘을 섞으면 취소 금액이 **두 번 빠진다**.)""")
        boolean canceled,
        @Schema(description = """
                **원 전표번호** — 이 줄이 무엇을 되돌린 것인지 역추적한다.
                · 취소 행이면 **원 매출번호**(발주처 2026-12-01 반대 기록 방식)
                · 반품 줄이면 **원 출고번호**
                그 밖에는 비어 있다.""")
        String sourceOutNo,
        @Schema(description = """
                이 줄을 되돌린 **취소 전표번호**. 값이 있으면 화면에 「취소됨」으로 보인다.
                ‼️집계에서는 빼지 않는다 — 상계는 음수 취소 행이 한다.""")
        String canceledByNo,
        @Schema(description = "출고 창고 id") Long warehouseId,
        @Schema(description = "출고 창고명(7p 재고위치). 이 컬럼 도입 전 매출은 비어 있다") String warehouseName,
        @Schema(description = """
                판매채널(레거시 `schDataDT.type1`). **학교 마스터에서 붙인다** — 매출 원장엔 없다.
                학교코드가 없거나 마스터에 그 학교가 없으면 null.
                ‼️아래 `orderChannel`(접수경로)과 **다른 축**이다 — 이름이 비슷해 섞기 쉽다.""")
        String salesChannel,
        @Schema(description = """
                **접수경로** — `ONLINE`(특약점 사이트) / `MANUAL`(수기 등록).
                주문조회(§2-1)의 같은 이름 칸과 **같은 값**이다(PM 전달 2026-11-16 §3).

                ★<b>비어 있으면 `MANUAL` 로 내려준다</b> — 저장값이 비어 있는 옛 매출·이관분까지
                포함해서다. 특약점 연동이 2026-11 에 열렸으므로 그 전 주문은 전부 수기가 맞고,
                <b>주문조회가 이미 같은 규칙</b>이다({@code OrderChannel.orDefault}).
                한쪽만 null 로 내리면 같은 주문이 화면마다 다르게 보인다.""",
                example = "MANUAL", requiredMode = Schema.RequiredMode.REQUIRED)
        com.daesung.sales.sale.entity.OrderChannel orderChannel,
        @Schema(description = "접수경로 한글명(수기 / 온라인)", example = "수기",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String orderChannelName,
        @Schema(description = """
                등록 묶음번호(E-yyyyMMdd-n) — **한 번의 등록**을 가리킨다(현장 피드백 2026-10-14 B-4).
                매출번호는 줄마다 따로 채번돼 묶음을 표현하지 못한다.
                ‼️이 컬럼 도입 전 매출은 null 이다 — 소급해 채우지 않았다(그때는 묶음이 기록되지 않았고,
                  날짜·거래처로 추측해 묶으면 없던 사실을 만드는 것이다).""")
        String entryNo,
        @Schema(description = "그 묶음 안의 등록 순번(1부터). 담당자가 친 순서다") Integer entrySeq,
        @Schema(description = """
                거래순번 — 그 거래처의 그 날 **몇 번째 주문**인가(10/27 명세 §3-6, 1부터).
                `entrySeq`(묶음 **안**의 줄 번호)와 다르다. 이쪽은 **묶음 자체**의 번호라,
                한 번 등록하면 그 안의 모든 줄이 같은 값을 갖는다.
                조회 조건 `tradeSeq`(거래처·거래일자와 함께)가 이 값을 본다.
                ‼️이 컬럼 도입 전 매출은 null 이다 — 소급해 채우지 않았다.""")
        Integer tradeSeq,
        @Schema(description = """
                「매출만(배송X)」 체크 여부 — 담당자가 등록할 때 고른 값.
                주문을 불러와 고칠 때 **체크 상태를 그대로 되살리는** 값이다(프론트 B-4④).
                ‼️"발송이 없다"와 다르다 — 특강·창고없음 건도 작업요청서를 만들지 않는다.
                이 컬럼 도입 전 매출은 null(= 체크 안 함).""")
        Boolean onlySales,
        @Schema(description = """
                공급가액을 담당자가 **직접 입력**했나(B-3).
                true 면 계산값이 아니라 손으로 맞춘 금액이다.""")
        boolean amountOverridden,
        String memo,

        @Schema(description = """
                ★**등록한 시각**. 거래일자(`salesDate`)와 <b>다르다</b> —
                "일자는 10월인데 11월에 입력한 건"을 가려내는 칸이다.

                ‼️12/10 차이분 이관이 그것 때문에 생겼다(발주처 2026-11-26):
                자사몰 10/31 수금이 **11/11에 기존 프로그램에 입력**돼,
                일자로 가르면 빠진다. 매출도 같은 일이 생길 수 있는데
                이 칸이 없어 **셀 수가 없었다.**""")
        java.time.LocalDateTime createdAt,

        @Schema(description = """
                **등록자**(발주처 2026-12-01). 물류 계정은 **자기가 등록한 반품만** 고칠 수 있어,
                화면이 남의 줄은 버튼을 **미리 잠그고** 누가 넣었는지 보여 줘야 한다.
                ‼️이 칸이 없어 화면이 눌러 보기 전에는 알 수가 없었다.
                이관분은 비거나 `system` 이다.""")
        String createdBy,

        @Schema(description = """
                ★**마지막으로 고친 시각.** 같은 건을 양쪽에서 고쳤는지 보는 칸이다
                (발주처 2026-11-26 ④ "양쪽에서 고친 경우 어느 쪽을 남기나").""")
        java.time.LocalDateTime updatedAt,

        @Schema(description = """
                **재고 경고**(차단 아님). 이 호출로 재고가 음수가 되면 담긴다.
                조회에서는 비어 있고 <b>수정·삭제·취소 응답에만</b> 채워진다
                (프론트 요청 2026-11-17 §6 — 「경고를 싣지 않는 세 경로」).

                ‼️음수 재고는 **막지 않는다**(발주처 2026-08-31). 경고만 보여 주면 된다.""")
        java.util.List<com.daesung.sales.inventory.dto.StockWarning> warnings
) {
    /**
     * @param division 이 매출 상품의 세부구분 마스터(null=미지정). 대분류는 여기서 파생된다 —
     *                 매출에 대분류를 복사해두지 않는 이유는 매핑이 바뀌면 과거 조회가 어긋나기 때문이다.
     */
    public static SaleResponse from(Sale s, SalesDivision division) {
        return from(s, division, null);
    }

    /**
     * @param schoolType 학교 마스터에서 찾은 구분(없으면 null). 매출 원장엔 없는 값이라 밖에서 넣는다.
     */
    public static SaleResponse from(Sale s, SalesDivision division,
                                    com.daesung.sales.school.entity.SchoolType schoolType) {
        return from(s, division, schoolType, null, true);
    }

    /**
     * 조회용 — 학교명 보완과 쿠폰 카운트를 함께 적용한다(9/27 회의 항목 13-③·⑤).
     *
     * @param schoolNameFallback 매출에 학교명이 비어 있을 때 쓸 마스터 이름(없으면 null).
     *        ★<b>덮어쓰지 않는다.</b> 매출에 적힌 이름은 등록 당시의 것이고 지금 마스터와
     *        다를 수 있다(통폐합·개명). 비어 있을 때만 채운다.
     * @param couponCount 쿠폰 포함 카운트. {@code false}(화면 기본)면 도서명에 <b>쿠폰</b>이
     *        든 상품의 <b>수량만</b> 0으로 본다 — 레거시 {@code 조회.vb:1335}
     *        {@code iif(CHARINDEX('쿠폰', bookName) > 0, 0, bookCnt)} 그대로다.
     *        ‼️<b>금액은 건드리지 않는다.</b> 쿠폰도 팔린 것은 맞고, '부수'로 세지 않을 뿐이다.
     *        ‼️판별이 <b>도서명 문자열</b>이라 이름이 바뀌면 조용히 빗나간다
     *        (더프원장 시행월의 {@code ##ERROR} 와 같은 함정). 상품 속성으로 옮길지는 확인 대상.
     */
    public static SaleResponse from(Sale s, SalesDivision division,
                                    com.daesung.sales.school.entity.SchoolType schoolType,
                                    String schoolNameFallback, boolean couponCount) {
        return from(s, division, schoolType, schoolNameFallback, null, couponCount);
    }

    /** 판매채널까지 붙인 조회용(2026-10-02 발주처 회신 — 레거시 조회화면 콤보). */
    public static SaleResponse from(Sale s, SalesDivision division,
                                    com.daesung.sales.school.entity.SchoolType schoolType,
                                    String schoolNameFallback, String salesChannel,
                                    boolean couponCount) {
        MajorCategory major = (division == null) ? null : division.getMajorCategory();
        String schoolName = (s.getSchoolName() != null && !s.getSchoolName().isBlank())
                ? s.getSchoolName() : schoolNameFallback;
        String productName = s.getProduct().getName();
        int qty = (!couponCount && productName != null && productName.contains("쿠폰"))
                ? 0 : s.getQty();
        // ★반품은 수량·금액을 음수로 내려준다(10/27 피드백 §3-2) — 서버는 합계를 직접
        //   계산하지 않고 화면이 행을 그대로 더하므로, 음수로 줘야 합산 시 자동으로 상쇄된다.
        //   저장(Sale)은 항상 양수+salesCategory 구분 방식을 그대로 유지한다 — 이 변환은
        //   응답(조회) 전용이고, 재고·재무 계산 등 다른 로직은 전혀 건드리지 않는다.
        boolean isReturn = s.getSalesCategory() == SalesCategory.RETURN;
        if (isReturn) {
            qty = -qty;
        }
        Long supplyAmount = isReturn ? negate(s.getSupplyAmount()) : s.getSupplyAmount();
        Long tax = isReturn ? negate(s.getTax()) : s.getTax();
        Long totalAmount = isReturn ? negate(s.getTotalAmount()) : s.getTotalAmount();
        return new SaleResponse(
                s.getId(), s.getSalesNo(), s.getSalesDate(),
                s.getPartner().getId(), s.getPartner().getCode(), s.getPartner().getName(),
                s.getPartner().getCityName(), s.getPartner().getName1(),
                s.getPartner().getRegion(), s.getPartner().getClientCategory(),
                s.getSchoolCode(), schoolName,
                (schoolType == null) ? null : schoolType.name(),
                (schoolType == null) ? null : schoolType.label(),
                s.getProduct().getGrade(),
                s.getProduct().getCatCode(), s.getProduct().getCatName(),
                s.getProduct().getSalesDivision(),
                (division == null) ? null : division.getName(),
                major, (major == null) ? null : major.label(),
                s.getProduct().getId(), s.getProduct().getCode(), productName, s.getBookRound(),
                s.getSalesType(), s.getShipmentType(),
                ShipmentType.labelOf(s.getShipmentType()),
                TradeClass.of(s.getSalesCategory()),
                (s.getSalesCategory() == null) ? null : TradeClass.of(s.getSalesCategory()).label(),
                s.getSalesCategory(),
                s.getUnitPrice(), s.getSupplyRate(), s.getDiscountAmount(), qty,
                supplyAmount, tax, totalAmount,
                s.isCanceled(),
                s.getSourceOutNo(), s.getCanceledByNo(),
                (s.getWarehouse() == null) ? null : s.getWarehouse().getId(),
                (s.getWarehouse() == null) ? null : s.getWarehouse().getName(),
                salesChannel,
                com.daesung.sales.sale.entity.OrderChannel.orDefault(s.getChannel()),
                com.daesung.sales.sale.entity.OrderChannel.orDefault(s.getChannel()).label(),
                s.getEntryNo(), s.getEntrySeq(), s.getTradeSeq(), s.getOnlySales(),
                s.isAmountOverridden(),
                s.getMemo(),
                // ★등록·수정 시각 — 거래일자와 다르다. "일자는 10월인데 11월에 입력한 건"을
                //   가려내는 칸이다(발주처 2026-11-26 12/10 차이분).
                s.getCreatedAt(), s.getCreatedBy(), s.getUpdatedAt(),
                // ★조회에는 재고 경고가 없다 — 수정·삭제·취소 응답에서 withWarnings 로 붙인다.
                null);
    }

    private static Long negate(Long v) {
        return (v == null) ? null : -v;
    }

    /**
     * 재고 경고를 붙인다. <b>조회 경로는 손대지 않으려고</b> 이 메서드를 둔다 —
     * {@code from(...)} 호출부가 수십 곳이라 인자를 늘리면 전부 바뀐다.
     *
     * <p>★레코드는 불변이라 사본을 만드는데, 필드가 51개여서 손으로 나열하면
     * 순서 하나 틀려도 조용히 엉뚱한 값이 들어간다. 그래서 <b>컴팩트 생성자에서
     * 기본값(null)을 주고</b>, 여기서는 {@code warnings} 만 바꾼 사본을 만든다.
     */
    public SaleResponse withWarnings(
            java.util.List<com.daesung.sales.inventory.dto.StockWarning> w) {
        if (w == null || w.isEmpty()) {
            return this;
        }
        return new SaleResponse(this, w);
    }

    /** {@link #withWarnings} 전용 — 경고만 바꾼 사본. 나열 실수를 막는다. */
    private SaleResponse(SaleResponse o,
                         java.util.List<com.daesung.sales.inventory.dto.StockWarning> w) {
        this(o.id(), o.salesNo(), o.salesDate(), o.partnerId(), o.partnerCode(), o.partnerName(),
                o.partnerCityName(), o.partnerName1(), o.region(), o.clientCategory(),
                o.schoolCode(), o.schoolName(), o.schoolType(), o.schoolTypeName(), o.grade(),
                o.catCode(), o.catName(), o.salesDivision(), o.salesDivisionName(),
                o.majorCategory(), o.majorCategoryName(), o.productId(), o.productCode(),
                o.productName(), o.bookRound(), o.salesType(), o.shipmentType(),
                o.shipmentTypeName(), o.tradeClass(), o.tradeClassName(), o.salesCategory(),
                o.unitPrice(), o.supplyRate(), o.discountAmount(), o.qty(), o.supplyAmount(),
                o.tax(), o.totalAmount(), o.canceled(), o.sourceOutNo(), o.canceledByNo(),
                o.warehouseId(), o.warehouseName(),
                o.salesChannel(), o.orderChannel(), o.orderChannelName(), o.entryNo(),
                o.entrySeq(), o.tradeSeq(), o.onlySales(), o.amountOverridden(), o.memo(),
                o.createdAt(), o.createdBy(), o.updatedAt(), w);
    }
}
