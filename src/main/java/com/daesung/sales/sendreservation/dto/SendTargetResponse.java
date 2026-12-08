package com.daesung.sales.sendreservation.dto;

import com.daesung.sales.sendreservation.entity.SendReservationTarget;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(name = "SendTargetResponse", description = "수신처 한 줄과 결과")
public record SendTargetResponse(
        @Schema(description = "수신처 id") Long id,
        @Schema(description = "받는 곳") String recipient,
        @Schema(description = "표시 이름") String displayName,
        @Schema(description = "상태", example = "SENT") String status,
        @Schema(description = "상태 이름", example = "발송") String statusName,
        @Schema(description = "‼️안 간 사유 — 조용히 삼키지 않는다") String failReason,
        @Schema(description = "보낸 시각") LocalDateTime sentAt
) {

    public static SendTargetResponse of(SendReservationTarget t) {
        return new SendTargetResponse(t.getId(), t.getRecipient(), t.getDisplayName(),
                t.getStatus().name(), t.getStatus().label(), t.getFailReason(), t.getSentAt());
    }
}
