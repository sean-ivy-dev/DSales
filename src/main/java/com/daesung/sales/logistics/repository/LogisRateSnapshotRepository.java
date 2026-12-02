package com.daesung.sales.logistics.repository;

import com.daesung.sales.logistics.entity.LogisRateSnapshot;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LogisRateSnapshotRepository extends JpaRepository<LogisRateSnapshot, Long> {

    /** 가장 최근에 찍은 묶음의 시각. 그 묶음이 「갱신 전」이다. */
    @Query("select max(s.takenAt) from LogisRateSnapshot s")
    Optional<LocalDateTime> latestTakenAt();

    List<LogisRateSnapshot> findByTakenAt(LocalDateTime takenAt);

    long countByTakenAt(LocalDateTime takenAt);
}
