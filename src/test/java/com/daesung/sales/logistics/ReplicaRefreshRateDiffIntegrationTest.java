package com.daesung.sales.logistics;

import static org.assertj.core.api.Assertions.assertThat;

import com.daesung.sales.dsre.gateway.LogisCostRate;
import com.daesung.sales.logistics.repository.LogisRateHistoryRepository;
import com.daesung.sales.logistics.service.LogisRateHistoryService;
import com.daesung.sales.support.IntegrationTestSupport;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * <b>사본 갱신</b>으로 되돌아간 단가를 전·후 비교로 이력에 남긴다(9번 ② 뒷부분).
 *
 * <p>‼️<b>사본 갱신은 우리 앱을 거치지 않는다</b> — DSRE2 사본을 운영 덤프로 통째로
 * 갈아끼우므로 그 순간 아무 기록도 남지 않는다. 시행코드 <b>1006 · 3566</b> 이 소리 없이
 * 되돌아간 것이 그래서다. 갱신 절차에서 전·후로 두 번 불러 그 빈틈을 메운다.
 *
 * <p>★<b>서비스를 직접 주입해</b> 검증한다 — 비교 메서드는 단가 목록을 <b>인자로</b> 받아
 * DSRE 게이트웨이와 무관하다. 그래서 DSRE 가 꺼진 테스트 환경에서도 규칙을 고정할 수 있다.
 *
 * <p>★검증은 <b>자기 시행코드로 범위를 좁힌다</b>(이력은 전역 조회다).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("사본 갱신 단가 비교(9번 ②)")
class ReplicaRefreshRateDiffIntegrationTest extends IntegrationTestSupport {

    /** 운영 시행코드와 겹치지 않는 대역. */
    private static final int BASE = 900_000 + (int) (System.nanoTime() % 50_000);

    @Autowired
    private LogisRateHistoryService historyService;

    @Autowired
    private LogisRateHistoryRepository historyRepository;

    @Test
    @DisplayName("값이 되돌아간 줄·사라진 줄·새로 생긴 줄을 「사본 갱신」으로 남긴다")
    void diffAfterRefresh() {
        token();
        int kept = BASE;          // 값이 그대로인 줄 — 이력이 안 생겨야 한다
        int changed = BASE + 1;   // 단가가 되돌아간 줄
        int vanished = BASE + 2;  // 갱신으로 **사라진** 줄 (1006 · 3566 과 같은 일)

        // ① 갱신 전 — 전량을 찍는다.
        List<LogisCostRate> before = new ArrayList<>();
        before.add(rate(kept, 50, 60));
        before.add(rate(changed, 55, 60));
        before.add(rate(vanished, 70, 70));
        var snap = historyService.takeSnapshot(before);
        assertThat(snap.rows()).isEqualTo(3);
        assertThat(snap.takenAt()).isNotNull();

        // ② 갱신 후 — changed 가 되돌아가고, vanished 가 없어지고, appeared 가 생겼다.
        int appeared = BASE + 3;
        List<LogisCostRate> after = new ArrayList<>();
        after.add(rate(kept, 50, 60));
        after.add(rate(changed, 50, 60));   // 55 → 50 으로 되돌아감
        after.add(rate(appeared, 80, 80));

        var diff = historyService.diffAgainstLatestSnapshot(after, "시험 사본 갱신");
        assertThat(diff.compared()).isEqualTo(3);
        assertThat(diff.changedRows()).as("값이 달라진 줄").isEqualTo(1);
        assertThat(diff.vanishedRows()).as("사라진 줄").isEqualTo(1);
        assertThat(diff.appearedRows()).as("새로 생긴 줄").isEqualTo(1);

        // 값이 그대로인 줄은 이력이 없다.
        assertThat(historyRepository.findByDtlCdOrderByChangedAtDescIdDesc(kept)).isEmpty();

        // 되돌아간 줄 — 바뀐 칸만, 출처는 사본 갱신.
        var ch = historyRepository.findByDtlCdOrderByChangedAtDescIdDesc(changed);
        assertThat(ch).hasSize(1);
        assertThat(ch.get(0).getFieldCode()).isEqualTo("paper");
        assertThat(ch.get(0).getOldValue()).isEqualTo("55");
        assertThat(ch.get(0).getNewValue()).isEqualTo("50");
        assertThat(ch.get(0).getSource()).isEqualTo(LogisRateHistoryService.SRC_REPLICA_REFRESH);
        assertThat(ch.get(0).getReason()).isEqualTo("시험 사본 갱신");
        assertThat(ch.get(0).getBatchNo()).as("한 묶음으로 묶인다").isNotBlank();

        // ★사라진 줄도 남는다 — 그게 1006 · 3566 때 없던 기록이다.
        var vn = historyRepository.findByDtlCdOrderByChangedAtDescIdDesc(vanished);
        assertThat(vn).hasSize(1);
        assertThat(vn.get(0).getFieldCode()).isEqualTo("row");
        assertThat(vn.get(0).getFieldName()).isEqualTo("단가 줄 자체");
        assertThat(vn.get(0).getOldValue()).isEqualTo("있음");
        assertThat(vn.get(0).getNewValue()).isNull();

        // 새로 생긴 줄.
        var ap = historyRepository.findByDtlCdOrderByChangedAtDescIdDesc(appeared);
        assertThat(ap).hasSize(1);
        assertThat(ap.get(0).getNewValue()).isEqualTo("생김");

        // 세 줄이 **같은 묶음**이라 화면에서 접어 볼 수 있다.
        assertThat(ch.get(0).getBatchNo()).isEqualTo(vn.get(0).getBatchNo());
        assertThat(ch.get(0).getBatchNo()).isEqualTo(ap.get(0).getBatchNo());
    }

    private static LogisCostRate rate(int dtlCd, int paper, int omr) {
        return new LogisCostRate(dtlCd, "P" + dtlCd, 2026, "시험상품", "1회",
                paper, omr, 70, 80, 90, 100, 1, "Y", LocalDateTime.now());
    }
}
