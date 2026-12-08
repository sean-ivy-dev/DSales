package com.daesung.sales.sendreservation.dto;

import com.daesung.sales.sendreservation.entity.SendChannel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

@Schema(name = "SendReservationCreateRequest", description = "예약발송 등록")
public record SendReservationCreateRequest(

        @Schema(description = "발송 수단", example = "EMAIL", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull SendChannel channel,

        @Schema(description = """
                제목. 이메일은 필수다.
                ‼️문자는 **넣으면 LMS·MMS 로 나간다**(지금 발송 화면과 같다) — 짧은 문자로 보내려면 비운다.""",
                example = "2027 모의고사 안내")
        @Size(max = 200) String title,

        @Schema(description = """
                내용.
                ‼️문자는 **1000자(2000byte)** 를 넘을 수 없다 — 넘으면 거부한다.""",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank String body,

        @Schema(description = "보내는 사람. 이메일=주소, 문자=발신번호",
                example = "noreply@daesung.co.kr", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 100) String sender,

        @Schema(description = "보내는 사람 표시 이름(이메일만)", example = "대성학력개발연구소")
        @Size(max = 100) String senderName,

        @Schema(description = """
                보낼 시각. ‼️**지난 시각은 거부**한다 —
                넣는 순간 바로 나가 버려 「예약」이 아니게 된다.""",
                example = "2026-12-24T09:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull LocalDateTime scheduledAt,

        @Schema(description = "수신처 목록", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty @Valid List<Target> targets
) {

    @Schema(name = "SendReservationTargetRequest", description = "수신처 한 줄")
    public record Target(
            @Schema(description = "받는 곳. 이메일=주소, 문자=번호(하이픈 있어도 된다)",
                    example = "teacher@school.kr", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 200) String recipient,

            @Schema(description = "화면에 보일 이름(학교·학원·거래처명)", example = "강남 하람도서")
            @Size(max = 200) String displayName
    ) {
    }
}
