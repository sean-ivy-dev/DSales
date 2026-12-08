package com.daesung.sales.batch.service;

import com.daesung.sales.sendreservation.service.SendReservationFileService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 예약발송 첨부 정리 — 보낸 지 오래된 첨부의 <b>내용만 비운다</b>.
 *
 * <p>★<b>줄은 남긴다.</b> "무엇을 붙여 보냈는지"는 기록이고, 지우면 나중에 되짚을 수 없다.
 * 비운 시각을 적어 "원래 없었다"와 "비웠다"를 가른다.
 *
 * <p>★매일 새벽 2시 — 담보만기(3시)·대시보드(4시)와 겹치지 않게 앞에 둔다.
 * 하루 한 번이라 실패해도 다음 날 다시 돈다.
 */
@Service
@ConditionalOnProperty(name = "daesung.send-reservation.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SendAttachmentPurgeBatch {

    public static final String JOB_NAME = "SEND_ATTACHMENT_PURGE";

    private final SendReservationFileService fileService;
    private final BatchJobRunner runner;

    @Scheduled(cron = "0 0 2 * * *")
    public void scheduled() {
        run(LocalDate.now());
    }

    /** @return 내용을 비운 첨부 수 */
    public com.daesung.sales.batch.entity.BatchJobRun run(LocalDate baseDate) {
        return runner.run(JOB_NAME, baseDate, 1, fileService::purgeOld);
    }
}
