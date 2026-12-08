package com.daesung.sales.sendreservation.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * ‼️올린 쪽이 보낸 파일명을 <b>그대로 믿지 않는다</b>.
 *
 * <p>지금은 내용을 DB 에 담아 파일명이 경로로 쓰이지 않지만,
 * 나중에 S3·폴더로 바꿀 때 이 자리가 비어 있으면 <b>그대로 구멍이 된다.</b>
 * 스프링을 띄우지 않는 단위 테스트라 빠르게 돈다.
 */
@DisplayName("예약발송 첨부 — 파일명에서 경로를 떼어 낸다")
class SendReservationFileNameTest {

    @Test
    @DisplayName("‼️상위 폴더로 올라가는 경로가 섞여 와도 이름만 남는다")
    void 상위경로() {
        assertThat(SendReservationFileService.safeName("../../etc/passwd")).isEqualTo("passwd");
        assertThat(SendReservationFileService.safeName("/var/tmp/보고서.pdf")).isEqualTo("보고서.pdf");
    }

    @Test
    @DisplayName("윈도 경로(역슬래시)도 떼어 낸다 — 담당자 PC 에서 올린다")
    void 윈도경로() {
        assertThat(SendReservationFileService.safeName("C:\\temp\\안내문.pdf")).isEqualTo("안내문.pdf");
    }

    @Test
    @DisplayName("이름이 비거나 점뿐이면 기본 이름을 쓴다 — 빈 이름이 저장되면 받는 쪽이 못 연다")
    void 빈이름() {
        assertThat(SendReservationFileService.safeName(null)).isEqualTo("첨부파일");
        assertThat(SendReservationFileService.safeName("   ")).isEqualTo("첨부파일");
        assertThat(SendReservationFileService.safeName("..")).isEqualTo("첨부파일");
        assertThat(SendReservationFileService.safeName("a/b/")).isEqualTo("첨부파일");
    }

    @Test
    @DisplayName("줄바꿈이 섞인 이름은 한 줄로 — 헤더에 들어가면 그 줄이 쪼개진다")
    void 줄바꿈제거() {
        assertThat(SendReservationFileService.safeName("보고서\n.pdf")).isEqualTo("보고서.pdf");
    }
}
