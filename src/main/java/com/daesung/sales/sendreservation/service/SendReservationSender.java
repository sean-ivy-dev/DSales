package com.daesung.sales.sendreservation.service;

import com.daesung.sales.sendreservation.config.SendReservationProperties;
import com.daesung.sales.sendreservation.repository.SendReservationRepository;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 예약발송 — <b>때가 되면 서버가 대신 보낸다</b>. 「PC 가 꺼져 있어도」가 이 클래스다.
 *
 * <h3>‼️두 번 보내지 않는 것이 이 기능의 전부다</h3>
 * 메일·문자는 <b>되돌릴 수 없다.</b> 나간 뒤에 아는 종류의 사고라 두 겹으로 막는다.
 *
 * <p><b>(1) 한 건을 둘이 집지 않게</b> — {@code PENDING → SENDING} 조건부 UPDATE 한 방으로
 * 집고, 바뀐 행이 1인 쪽만 보낸다. 읽고-판단하고-쓰면 그 사이에 끼어든 쪽과 둘 다 보낸다.
 * ★서버가 한 대여도 필요하다 — 되돌리기·재시작과 겹칠 수 있다.
 *
 * <p><b>(2) 다시 집어도 보낸 줄은 건너뛰게</b> — <b>수신처 한 줄을 보낼 때마다 바로 기록</b>한다.
 * 예전에는 다 보내고 한 번에 썼는데, 500통 중 300번째에서 서버가 죽으면 기록이 하나도 안 남아
 * 되돌린 뒤 <b>앞 300통이 또 나갔다</b>(PM 지적 2026-12-08).
 *
 * <p>그래도 <b>보내자마자 죽으면 그 한 줄은 다시 나갈 수 있다.</b> 더 줄이려면 받는 쪽이
 * 같은 요청을 두 번 받아도 한 번만 처리해 줘야 하는데 그런 수단이 없다.
 * <b>최대 한 줄</b>이고, 500통이 다시 나가는 일은 없다.
 *
 * <p>‼️<b>운영과 시험은 DB 가 다르다</b>(배포 워크플로의 DB_HOST / PROD_DB_HOST).
 * 시험 서버가 운영 예약을 집어 가는 일은 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SendReservationSender {

    private final SendReservationRepository repository;
    private final SendReservationStep step;
    private final SendReservationProperties properties;

    /** 호스트명 — 어느 서버가 집었는지 남긴다. 못 읽으면 빈 값 대신 표시를 남긴다. */
    private final String host = resolveHost();

    /**
     * 보낼 때가 된 예약을 집어 보낸다. 배치가 1분마다 부른다.
     *
     * <p>★트랜잭션은 {@link SendReservationStep} 이 쥔다 — 같은 클래스 안에서 부르면
     * 프록시를 거치지 않아 {@code @Transactional} 이 <b>적용되지 않기</b> 때문이다.
     *
     * @return 이번에 처리한 건 수
     */
    public int sendDue() {
        if (!properties.enabled()) {
            return 0;
        }
        step.releaseStuck();

        List<Long> due = repository.findDueIds(LocalDateTime.now(),
                PageRequest.of(0, properties.batchSize()));

        int done = 0;
        for (Long id : due) {
            // ★집는 것과 보내는 것을 나눈다 — 집기는 짧은 트랜잭션이어야 한다.
            if (repository.claim(id, host, LocalDateTime.now()) != 1) {
                continue;   // 누가 먼저 집었다. 그냥 넘어간다.
            }
            try {
                sendOne(id);
                done++;
            } catch (RuntimeException e) {
                // ‼️로그 본문에 값을 끼우지 않는다(줄바꿈이 섞이면 한 줄이 쪼개져 읽는 쪽이 속는다).
                //   무엇이 왜 실패했는지는 예약 줄에 남는다 — 그게 담당자가 보는 기록이다.
                log.warn("예약발송 실패", e);
                step.markFailed(id, e.getMessage());
            }
        }
        return done;
    }

    /** 한 건 — 준비 → 수신처마다 끊어서 보내기 → 결과 적기. */
    public void sendOne(Long id) {
        SendReservationStep.Prepared p = step.prepare(id);
        if (p == null) {
            return;     // 준비 단계에서 실패로 끝냈다.
        }
        for (Long targetId : p.targetIds()) {
            step.sendToOne(targetId, p);
        }
        step.finishOne(id);
    }

    private static String resolveHost() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown-host";
        }
    }
}
