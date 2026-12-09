package com.daesung.sales.sendreservation.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 바로 보내기 — 등록되자마자 <b>곧바로</b> 집어 보낸다.
 *
 * <p>‼️<b>커밋된 뒤에</b> 돈다({@code AFTER_COMMIT}). 커밋 전에 돌면 발송기가
 * 아직 저장되지 않은 줄을 찾아 못 보낸다.
 *
 * <p>‼️<b>다른 스레드에서</b> 돈다({@code @Async}). 같은 스레드에서 보내면
 * 담당자가 누른 화면이 <b>다 보낼 때까지 멈춘다</b> — 지금 PC 가 멈추던 것과 같아진다.
 *
 * <p>★여기서 못 보내도 잃어버리지 않는다 — 1분마다 도는 발송기가 <b>다시 집어 간다</b>.
 * 이 경로는 "1분을 기다리지 않게" 하는 지름길일 뿐이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImmediateSendListener {

    private final SendReservationSender sender;

    @Async("sendReservationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onImmediate(SendReservationService.ImmediateSendEvent event) {
        try {
            sender.sendOne(event.reservationId());
        } catch (RuntimeException e) {
            // ‼️여기서 터져도 잃어버리지 않는다 — 발송기가 다시 집어 간다.
            //   로그 본문에 값을 끼우지 않는다(줄바꿈이 섞이면 한 줄이 쪼개진다).
            log.warn("바로 보내기 실패 — 발송기가 다시 집어 간다", e);
        }
    }
}
