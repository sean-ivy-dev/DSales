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
                보낼 시각.

                ‼️**비우면 「바로 보내기」**다 — 서버가 곧바로 집어 보낸다(1분을 기다리지 않는다).
                ‼️시각을 넣을 때 **지난 시각은 거부**한다 — 넣는 순간 바로 나가 「예약」이 아니게 된다.""",
                example = "2026-12-24T09:00:00")
        LocalDateTime scheduledAt,

        @Schema(description = """
                ‼️**중복 등록을 막는 열쇠**(선택이지만 화면은 반드시 보낼 것).

                서버에 들어갔는데 응답이 끊기면 담당자는 보냈는지 모르고 다시 누른다 →
                **같은 메일이 두 번 나간다.** 화면이 만든 열쇠를 함께 보내면
                같은 열쇠로 또 와도 서버가 **이미 받은 건을 그대로 돌려준다**(두 번 등록되지 않는다).

                한 번 보낼 때마다 새 값을 만든다. [수정]으로 다시 보낼 때도 새 값이다.""",
                example = "9f1c2a7e-3b40-4a1d-9f0e-2c7b1a4d5e6f")
        @Size(max = 64) String requestKey,

        @Schema(description = """
                보낸 **PC 이름 또는 윈도 사용자 이름**.

                ★연구소는 DSRE 아이디 하나를 여러 분이 같이 쓰므로 「누가」가 공용 아이디로만
                남는다. 되짚을 실마리로 이 값을 함께 받는다.

                ‼️**화면이 적어 보내는 값**이라 서버가 검증한 신원이 아니다 —
                "누구인지"를 가리는 근거로 쓰지 말 것.""",
                example = "DSRE-PC-03 / hongkd")
        @Size(max = 100) String sentFrom,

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
