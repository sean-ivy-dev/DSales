package com.daesung.sales.consignment.repository;

import com.daesung.sales.consignment.entity.ConsignmentReturn;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 위탁 반품 이력. */
public interface ConsignmentReturnRepository extends JpaRepository<ConsignmentReturn, Long> {

    Optional<ConsignmentReturn> findByReturnNo(String returnNo);

    /**
     * 되돌리기용 — <b>행을 잠그고</b> 읽는다.
     *
     * <p>‼️잠그지 않으면 같은 반품을 <b>둘이 동시에 되돌려</b> 재고가 두 번 움직인다
     * (위탁 정산에서 실제로 겪었던 결함과 같은 모양 — `findByIdForUpdate` 참고).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ConsignmentReturn r where r.returnNo = :returnNo")
    Optional<ConsignmentReturn> findByReturnNoForUpdate(@Param("returnNo") String returnNo);

    List<ConsignmentReturn> findByConsignmentOutIdOrderByProcessedDateDescIdDesc(Long consignmentOutId);

    /** 출고/반품 조회가 쓰는 기간 조회 — <b>되돌린 건은 뺀다</b>(없던 일이 된 반품이다). */
    @Query("""
            select r from ConsignmentReturn r
              join fetch r.consignmentOut co
              join fetch co.product
              join fetch co.partner
             where r.canceled = false
               and (:from is null or r.processedDate >= :from)
               and (:to   is null or r.processedDate <= :to)
            """)
    List<ConsignmentReturn> findForShippedView(@Param("from") LocalDate from,
                                               @Param("to") LocalDate to);

    /**
     * [화면] <b>거래처 · 기간</b>으로 반품 이력을 찾는다(프론트 지적 2026-12-01 ④).
     *
     * <p>‼️미결 id 로만 부를 수 있어 <b>전량 정산·전량 반품으로 닫힌 출고의 이력에는
     * 닿을 길이 없었다</b> — 미결 목록이 잔여가 남은 것만 주기 때문이다.
     * 되돌려야 할 반품이 하필 그런 건일 수 있다.
     *
     * <p>★<b>되돌린 것도 함께</b> 돌려준다 — 화면이 「이미 되돌림」으로 보여 줘야
     * 담당자가 두 번 누르지 않는다.
     */
    @Query("""
            select r from ConsignmentReturn r
              join fetch r.consignmentOut co
              join fetch co.product
              join fetch co.partner
             where (:partnerId is null or co.partner.id = :partnerId)
               and (:from is null or r.processedDate >= :from)
               and (:to   is null or r.processedDate <= :to)
             order by r.processedDate desc, r.id desc
            """)
    List<ConsignmentReturn> findForScreen(@Param("partnerId") Long partnerId,
                                          @Param("from") LocalDate from,
                                          @Param("to") LocalDate to);
}