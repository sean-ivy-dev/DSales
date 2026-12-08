package com.daesung.sales.batch.service;

import com.daesung.sales.sendreservation.service.SendReservationSender;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 예약발송 — <b>1분마다</b> 보낼 때가 된 건을 집어 보낸다.
 *
 * <p>‼️<b>다른 배치와 달리 이력 표에 한 줄씩 남기지 않는다.</b>
 * 담보만기·DSRE 동기화는 하루 한 번이라 실행 이력이 뜻이 있지만,
 * 이것은 하루 1,440번 돌아서 그대로 남기면 <b>이력 표가 그것으로 뒤덮인다.</b>
 * 결과는 예약 건마다 그 줄에 남는다(상태 · 보낸 수 · 실패 사유) — 그게 담당자가 보는 기록이다.
 *
 * <p>★<b>설정이 꺼져 있으면 빈 자체가 안 뜬다.</b> 발송 설정이 비어 있는 채로 돌면
 * 조용히 실패하는데 담당자는 보냈다고 믿는다.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "daesung.send-reservation.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SendReservationBatch {

    private final SendReservationSender sender;

    /** 1분마다. 앞 실행이 길어지면 겹치지 않게 <b>끝난 뒤 1분</b>을 센다. */
    @Scheduled(fixedDelayString = "60000", initialDelayString = "30000")
    public void tick() {
        try {
            int sent = sender.sendDue();
            if (sent > 0) {
                log.info("예약발송 — {}건 처리", sent);
            }
        } catch (RuntimeException e) {
            // ‼️여기서 터지면 스케줄러가 멈춘다 — 그러면 그 뒤 예약이 영영 안 나간다.
            log.error("예약발송 배치 오류", e);
        }
    }
}
