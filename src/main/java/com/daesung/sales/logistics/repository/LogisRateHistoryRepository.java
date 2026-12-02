package com.daesung.sales.logistics.repository;

import com.daesung.sales.logistics.entity.LogisRateHistory;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LogisRateHistoryRepository extends JpaRepository<LogisRateHistory, Long> {

    /** 시행코드 한 줄의 이력(시간 역순). 화면의 [이력] 버튼이 쓴다. */
    List<LogisRateHistory> findByDtlCdOrderByChangedAtDescIdDesc(Integer dtlCd);

    /**
     * 기간·시행코드·출처로 보는 목록.
     *
     * <p>‼️페이징은 <b>SQL</b> 로 한다 — 일괄 반영 한 번에 수백 줄이 생기므로
     * 자바에서 걸러내면 총 건수·페이지 수가 틀어진다.
     */
    @Query("""
            select h from LogisRateHistory h
             where (:from is null or h.changedAt >= :from)
               and (:to is null or h.changedAt <= :to)
               and (:dtlCd is null or h.dtlCd = :dtlCd)
               and (:source is null or h.source = :source)
               and (:batchNo is null or h.batchNo = :batchNo)
             order by h.changedAt desc, h.id desc
            """)
    Page<LogisRateHistory> search(@Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to,
                                  @Param("dtlCd") Integer dtlCd,
                                  @Param("source") String source,
                                  @Param("batchNo") String batchNo,
                                  Pageable pageable);

    /**
     * 일괄 묶음 요약 — 「2026-11-23 일괄 반영(312줄)」로 접어 보이게 하는 값.
     *
     * <p>묶음 번호가 없는 줄(개별 수정)은 접을 것이 없으므로 제외한다.
     */
    @Query("""
            select h.batchNo as batchNo, h.source as source, min(h.changedAt) as changedAt,
                   max(h.changedBy) as changedBy, count(h) as rowCount
              from LogisRateHistory h
             where h.batchNo is not null
               and (:from is null or h.changedAt >= :from)
               and (:to is null or h.changedAt <= :to)
             group by h.batchNo, h.source
             order by min(h.changedAt) desc
            """)
    List<BatchAgg> batches(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** {@link #batches} 투영. */
    interface BatchAgg {
        String getBatchNo();

        String getSource();

        LocalDateTime getChangedAt();

        String getChangedBy();

        long getRowCount();
    }
}
