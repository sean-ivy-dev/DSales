package com.daesung.sales.consignment.repository;

import com.daesung.sales.consignment.entity.ConsignmentOut;
import com.daesung.sales.consignment.entity.ConsignmentStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import org.springframework.data.repository.query.Param;

public interface ConsignmentOutRepository extends JpaRepository<ConsignmentOut, Long> {
    Optional<ConsignmentOut> findBySourceOutNo(String sourceOutNo);

    /**
     * 미결 1건을 비관적 쓰기락(SELECT ... FOR UPDATE)으로 로드. 정산/반품의 read-modify-write를
     * 동일 행에 대해 직렬화 → 동시 정산 시 lost update·초과정산 방지(재고의 원자적 UPDATE와 대칭).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConsignmentOut c where c.id = :id")
    Optional<ConsignmentOut> findByIdForUpdate(Long id);

    List<ConsignmentOut> findByPartnerIdAndStatus(Long partnerId, ConsignmentStatus status);

    /** 특정 거래처의 미결(잔여>0) 위탁출고. product를 함께 로드해 N+1 방지. */
    @Query("select c from ConsignmentOut c join fetch c.product"
            + " where c.partner.id = :partnerId and c.remainingQty <> 0 order by c.id")
    List<ConsignmentOut> findPending(Long partnerId);

    /**
     * <b>전 거래처</b>의 미결 위탁출고(2026-10-08). 거래처를 안 고르고 전체를 훑는 조회다.
     *
     * <p>화면이 기간 데이터를 전부 받아 걸러 쓰고 있어서 열었다 —
     * 미결은 거래처가 늘수록 쌓이기만 하는 자료라 전부 받아 거르는 방식은 오래 못 간다.
     * 거래처를 함께 로드해 목록에 이름을 붙일 때 N+1 이 나지 않게 한다.
     */
    @Query("select c from ConsignmentOut c join fetch c.product join fetch c.partner"
            + " where c.remainingQty <> 0 order by c.partner.id, c.id")
    List<ConsignmentOut> findAllPending();
    // ★조건이 `> 0`이 아니라 `<> 0`인 이유: 초과정산 차단을 제거한 뒤(발주처 2026-08-31)
    //   잔여가 **음수**가 될 수 있다. `> 0`으로 두면 초과된 미결이 화면에서 사라져
    //   "경고만 주고 담당자가 수기로 정리한다"는 요구를 만족할 수 없다 — 보여야 고친다.

    /**
     * 전 거래처 미결 백로그(건수·잔여수량 합). 대시보드 '위탁 정산 대기' 카드용.
     *
     * <p>거래처별 조회({@link #findPending})를 전 거래처로 돌려 세면 되지만,
     * 그러면 거래처 수만큼 쿼리가 나가고 화면은 <b>숫자 두 개</b>만 쓴다.
     * <p>‼️반환 타입을 {@code Object[]}로 쓰면 안 된다 — Hibernate가 <b>행 배열을 한 겹 더 감싸</b>
     * {@code Object[]{Object[]{건수, 합계}}}로 준다. 그대로 읽으면 ClassCastException이 나고
     * 화면에는 카드가 통째로 사라진다(조용히 틀리는 쪽이라 실제로 한 번 겪었다).
     * 스칼라 두 개는 따로 세는 편이 안전하고, 쿼리도 그대로 인덱스를 탄다.
     */
    @Query("select count(c) from ConsignmentOut c where c.remainingQty <> 0")
    long countPending();

    /**
     * 미결 잔여수량 합. {@link #countPending}과 짝 — <b>같은 WHERE</b>를 쓴다.
     *
     * <p>‼️예전엔 여기만 {@code > 0}이었다. 초과정산 차단을 제거한 뒤(발주처 2026-08-31)
     * 잔여가 음수일 수 있는데, {@code > 0}로 두면 그 건이 <b>건수엔 들어가는데 합에선 빠져서</b>
     * "건수는 3건인데 합은 2건치 수량만"처럼 대시보드 숫자가 서로 안 맞았다. 음수도 포함해야
     * 순(net) 잔여를 그대로 보여준다 — 초과정산분이 다른 미결의 잔여를 상쇄하는 게 사실과 맞다.
     */
    @Query("select coalesce(sum(c.remainingQty), 0) from ConsignmentOut c where c.remainingQty <> 0")
    long sumPendingQty();

    /**
     * 발송 단위(일자·거래처·학교·분류)의 <b>위탁출고</b> 도서별 지시 목록.
     *
     * <p>근거: 검수피드백 2026-09-30 p.12 — "위탁출고 등록 시 물류 [작업요청서] 내역에
     * 반영되지 않는 문제가 있습니다. <b>위탁출고도 실제 출고가 발생하므로</b> 작업요청서에
     * 포함되어야 합니다".
     *
     * <p>★<b>매출 쪽 {@code workOrderLines} 로는 못 잡는다.</b> 위탁출고 시점엔 매출이 없다 —
     * 미결로 나가고 정산할 때 비로소 매출이 선다. 그래서 미결원장에서 따로 뽑아 합친다.
     *
     * <p>★<b>수량을 두 가지로 낸다</b>(PM 2026-12-07 (가)안).
     * <ul>
     *   <li>{@code qty} = 원출고({@code originalQty}) — <b>발송완료</b> 건에 쓴다. 이미 나간 상자는
     *       나중에 반품해도 그대로다.</li>
     *   <li>{@code currentQty} = 반품을 뺀 수량({@code totalQty}) — <b>발송 전</b> 건에 쓴다.
     *       ‼️예전엔 늘 원출고만 써서, 발송 전에 위탁 반품으로 되돌려도 작업요청서 수량이
     *       그대로 남았다 — 물류가 <b>원래 수량을 그대로 쌀 수 있었다</b>(프론트 지적 12/7).</li>
     * </ul>
     * 어느 쪽을 쓸지는 발송 상태를 아는 {@code WorkService} 가 정한다.
     */
    @org.springframework.data.jpa.repository.Query("""
            select c.tradeDate as tradeDate, c.partner.id as partnerId,
                   coalesce(c.schoolCode, '') as schoolCode,
                   coalesce(p.salesDivision, '') as tradeClass,
                   p.catCode as catCode, p.catName as catName,
                   p.code as productCode, p.name as productName,
                   c.unitPrice as unitPrice, c.supplyRate as supplyRate,
                   sum(c.originalQty) as qty, sum(c.totalQty) as currentQty
              from ConsignmentOut c join c.product p
             where c.tradeDate between :from and :to
             group by c.tradeDate, c.partner.id, coalesce(c.schoolCode, ''),
                      coalesce(p.salesDivision, ''), p.catCode, p.catName, p.code, p.name,
                      c.unitPrice, c.supplyRate
            """)
    java.util.List<ConsignWorkOrderLine> workOrderLines(
            @org.springframework.data.repository.query.Param("from") java.time.LocalDate from,
            @org.springframework.data.repository.query.Param("to") java.time.LocalDate to);

    /**
     * 거래명세서에 실을 <b>위탁출고 미결 잔여</b>(PM 2026-12-07 — 한 표에 섞고 비고 「위탁출고」).
     *
     * <p>★<b>미결 잔여만</b>({@code remainingQty > 0}) — 정산된 만큼은 정산일에 <b>매출 줄</b>로
     * 이미 실린다. 원출고를 그대로 실으면 부분정산 건이 두 번 세진다.
     * <p>★기간은 <b>출고일</b>({@code tradeDate}) — 매출 줄은 정산일, 위탁 줄은 출고일이다.
     * <p>상품 노출 조건은 출고/반품 조회({@code SaleRepository.CONSIGN_SHIPPED_WHERE})와 같다.
     */
    @Query("""
            select co from ConsignmentOut co join fetch co.product cp
             where co.partner.id = :partnerId
               and co.tradeDate between :from and :to
               and co.remainingQty > 0
               and (coalesce(cp.stockManaged, true) = true
                    or coalesce(cp.ledgerVisible, true) = true)
             order by co.tradeDate, co.id
            """)
    java.util.List<ConsignmentOut> statementLines(
            @org.springframework.data.repository.query.Param("partnerId") Long partnerId,
            @org.springframework.data.repository.query.Param("from") java.time.LocalDate from,
            @org.springframework.data.repository.query.Param("to") java.time.LocalDate to);

    /**
     * 주문조회의 <b>네 칸 키</b>(거래일·거래처·학교·분류)에 해당하는 위탁출고.
     * 위탁출고 수정·삭제가 대상 주문을 찾을 때 쓴다(PM 2026-12-07).
     *
     * <p>‼️키 규칙은 작업요청서·주문조회와 같다 — 학교·분류는 빈 값을 '' 로 맞춘다
     * ({@code OrderProgress.orderKey}). 어긋나면 화면의 주문과 다른 위탁을 지운다.
     */
    @Query("""
            select co from ConsignmentOut co join fetch co.product cp
             where co.tradeDate = :tradeDate and co.partner.id = :partnerId
               and coalesce(co.schoolCode, '') = :schoolCode
               and coalesce(cp.salesDivision, '') = :tradeClass
             order by co.id
            """)
    java.util.List<ConsignmentOut> findByOrderKey(
            @org.springframework.data.repository.query.Param("tradeDate") java.time.LocalDate tradeDate,
            @org.springframework.data.repository.query.Param("partnerId") Long partnerId,
            @org.springframework.data.repository.query.Param("schoolCode") String schoolCode,
            @org.springframework.data.repository.query.Param("tradeClass") String tradeClass);

    /** 그 위탁출고들에 정산 이력이 있는가(되돌린 것 포함). 수정·삭제를 막는 근거다. */
    @Query("select count(s) from ConsignmentSettlement s where s.consignmentOut.id in :ids")
    long countSettlements(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    /** 그 위탁출고들에 반품 이력이 있는가(되돌린 것 포함). */
    @Query("select count(r) from ConsignmentReturn r where r.consignmentOut.id in :ids")
    long countReturns(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    /** 그 위탁출고들이 정산 초안에 담겨 있는가. */
    @Query("select count(l) from SettlementDraftLine l where l.consignmentOut.id in :ids")
    long countDraftLines(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    /**
     * 같은 네 칸 키에 <b>등록번호 없는 매출</b>이 있는가 — 이관분이 위탁 발송과 같은 키를 쓸 수 있다.
     * 있으면 발송 건은 지우지 않는다(그 매출의 작업요청서가 함께 사라진다).
     */
    @Query("""
            select count(s) from Sale s
             where s.salesDate = :tradeDate and s.partner.id = :partnerId
               and coalesce(s.schoolCode, '') = :schoolCode
               and coalesce(s.tradeClass, '') = :tradeClass
               and (s.entryNo is null or s.entryNo = '')
               and s.canceled = false
            """)
    long countLegacySalesOnKey(
            @org.springframework.data.repository.query.Param("tradeDate") java.time.LocalDate tradeDate,
            @org.springframework.data.repository.query.Param("partnerId") Long partnerId,
            @org.springframework.data.repository.query.Param("schoolCode") String schoolCode,
            @org.springframework.data.repository.query.Param("tradeClass") String tradeClass);

    /** 작업요청서에 실을 위탁출고 한 줄. */
    interface ConsignWorkOrderLine {
        java.time.LocalDate getTradeDate();

        Long getPartnerId();

        String getSchoolCode();

        String getTradeClass();

        String getCatCode();

        /** 분류명. 근거: 발주처 검수 F-29 — 작업요청서에 분류가 코드로 보인다는 지적. */
        String getCatName();

        String getProductCode();

        String getProductName();

        Integer getUnitPrice();

        Integer getSupplyRate();

        /** 원출고 수량 합 — 발송완료 건에 쓴다. */
        Long getQty();

        /** 반품을 뺀 수량 합 — 발송 전 건에 쓴다. */
        Long getCurrentQty();
    }

}