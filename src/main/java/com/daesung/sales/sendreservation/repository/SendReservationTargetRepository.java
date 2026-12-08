package com.daesung.sales.sendreservation.repository;

import com.daesung.sales.sendreservation.entity.SendReservationTarget;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SendReservationTargetRepository extends JpaRepository<SendReservationTarget, Long> {

    List<SendReservationTarget> findByReservationIdOrderByIdAsc(Long reservationId);
}
