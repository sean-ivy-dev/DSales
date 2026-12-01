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
}
