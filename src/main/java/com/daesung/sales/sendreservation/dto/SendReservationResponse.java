package com.daesung.sales.sendreservation.dto;

import com.daesung.sales.sendreservation.entity.SendReservation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

@Schema(name = "SendReservationResponse", description = "예약발송 건")
public record SendReservationResponse(

        @Schema(description = "예약 id", example = "12") Long id,
        @Schema(description = "발송 수단", example = "EMAIL") String channel,
        @Schema(description = "발송 수단 이름", example = "이메일") String channelName,
        @Schema(description = "제목") String title,
        @Schema(description = "내용") String body,
        @Schema(description = "보내는 사람") String sender,
        @Schema(description = "보내는 사람 표시 이름") String senderName,
        @Schema(description = "보낼 시각") LocalDateTime scheduledAt,
        @Schema(description = "바로 보내기로 들어온 건인지 — 목록에서 구분해 보여 준다") boolean immediate,

        @Schema(description = "상태", example = "PENDING") String status,
        @Schema(description = "상태 이름", example = "대기") String statusName,

        @Schema(description = "수신처 수") int totalCount,
        @Schema(description = "보낸 수") int sentCount,
        @Schema(description = "못 보낸 수") int failCount,
        @Schema(description = "‼️시험 서버에서 막힌 수(운영에서는 0)") int blockedCount,
        @Schema(description = "건 전체가 실패한 사유") String failReason,

        @Schema(description = "발송 시작") LocalDateTime startedAt,
        @Schema(description = "발송 끝") LocalDateTime finishedAt,

        @Schema(description = "‼️예약을 건 계정 — **서버가 검증한 신원**이다") String createdBy,
        @Schema(description = "보낸 PC·윈도 사용자(화면이 적어 보낸 값 — 검증된 신원 아님)") String sentFrom,
        @Schema(description = "등록 시각") LocalDateTime createdAt,
        @Schema(description = "취소한 계정") String canceledBy,
        @Schema(description = "취소 시각") LocalDateTime canceledAt,

        @Schema(description = "첨부 수") int fileCount,
        @Schema(description = "수신처 목록. 목록 조회에서는 비워 보낸다(건수만 쓴다)")
        List<SendTargetResponse> targets
) {

    /** 목록용 — 수신처는 싣지 않는다(건수만 쓴다. 다 실으면 한 화면이 수천 줄이 된다). */
    public static SendReservationResponse summary(SendReservation r) {
        return of(r, List.of());
    }

    public static SendReservationResponse detail(SendReservation r) {
        return of(r, r.getTargets().stream().map(SendTargetResponse::of).toList());
    }

    private static SendReservationResponse of(SendReservation r, List<SendTargetResponse> targets) {
        return new SendReservationResponse(
                r.getId(),
                r.getChannel().name(), r.getChannel().label(),
                r.getTitle(), r.getBody(), r.getSender(), r.getSenderName(), r.getScheduledAt(),
                r.isImmediate(),
                r.getStatus().name(), r.getStatus().label(),
                r.getTotalCount(), r.getSentCount(), r.getFailCount(), r.getBlockedCount(),
                r.getFailReason(),
                r.getStartedAt(), r.getFinishedAt(),
                r.getCreatedBy(), r.getSentFrom(), r.getCreatedAt(),
                r.getCanceledBy(), r.getCanceledAt(),
                r.getFiles().size(), targets);
    }
}
