package com.daesung.sales.sendreservation.repository;

import com.daesung.sales.sendreservation.entity.SendChannel;
import com.daesung.sales.sendreservation.entity.SendReservation;
import com.daesung.sales.sendreservation.entity.SendReservationStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SendReservationRepository extends JpaRepository<SendReservation, Long> {

    /**
     * ‼️<b>이 한 줄이 두 번 발송을 막는다.</b>
     *
     * <p>서버가 둘(운영·시험)이고 같은 배포가 올라가므로, 둘 다 1분마다 같은 예약을 본다.
     * 읽고-판단하고-쓰면 그 사이에 상대가 끼어들어 <b>같은 건이 두 번 나간다.</b>
     * 그래서 <b>조건부 UPDATE 한 방</b>으로 집는다 — 바뀐 행이 1인 쪽만 가져간다
     * (재고 잔량을 {@code qty = qty + :delta} 로 고치는 것과 같은 규율이다).
     *
     * @return 1이면 내가 집었다. 0이면 상대가 먼저 집었다 — 그냥 넘어간다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update SendReservation r
               set r.status = com.daesung.sales.sendreservation.entity.SendReservationStatus.SENDING,
                   r.claimedBy = :host,
                   r.claimedAt = :now,
                   r.startedAt = :now
             where r.id = :id
               and r.status = com.daesung.sales.sendreservation.entity.SendReservationStatus.PENDING
            """)
    int claim(@Param("id") Long id, @Param("host") String host, @Param("now") LocalDateTime now);

    /** 보낼 때가 된 대기 건. 오래된 것부터 — 밀린 예약이 뒤로 밀리지 않게. */
    @Query("""
            select r.id from SendReservation r
             where r.status = com.daesung.sales.sendreservation.entity.SendReservationStatus.PENDING
               and r.scheduledAt <= :now
             order by r.scheduledAt asc, r.id asc
            """)
    List<Long> findDueIds(@Param("now") LocalDateTime now, Pageable limit);

    /**
     * ‼️집어 간 채로 멈춘 건 — 서버가 죽었거나 배포로 내려갔을 때 생긴다.
     * 그대로 두면 <b>영영 안 나간다.</b> 일정 시간이 지나면 되돌려 다음 차례에 다시 집게 한다.
     */
    @Query("""
            select r.id from SendReservation r
             where r.status = com.daesung.sales.sendreservation.entity.SendReservationStatus.SENDING
               and r.claimedAt < :before
            """)
    List<Long> findStuckIds(@Param("before") LocalDateTime before);

    @Query("""
            select r from SendReservation r
             where (:channel is null or r.channel = :channel)
               and (:status is null or r.status = :status)
               and (:from is null or r.scheduledAt >= :from)
               and (:to is null or r.scheduledAt <= :to)
               and (:keyword is null
                    or lower(coalesce(r.title, '')) like :keyword
                    or exists (select 1 from SendReservationTarget t
                                where t.reservation = r
                                  and (lower(t.recipient) like :keyword
                                       or lower(coalesce(t.displayName, '')) like :keyword)))
            """)
    Page<SendReservation> search(@Param("channel") SendChannel channel,
                                 @Param("status") SendReservationStatus status,
                                 @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to,
                                 @Param("keyword") String keyword,
                                 Pageable pageable);

    /** 보관 기간이 지난 첨부를 비울 대상 — 다 보낸 지 오래된 건. */
    @Query("""
            select distinct r from SendReservation r
              join r.files f
             where r.finishedAt is not null
               and r.finishedAt < :before
               and f.purgedAt is null
            """)
    List<SendReservation> findFinishedBefore(@Param("before") LocalDateTime before);

    /** ‼️같은 요청 열쇠로 이미 받은 건 — 두 번 등록하지 않으려고 본다. */
    Optional<SendReservation> findByRequestKey(String requestKey);

    @Query("select r from SendReservation r left join fetch r.targets where r.id = :id")
    Optional<SendReservation> findWithTargets(@Param("id") Long id);
}
