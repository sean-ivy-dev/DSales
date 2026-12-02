package com.daesung.sales.logistics.service;

import com.daesung.sales.common.audit.CurrentAuditor;
import com.daesung.sales.dsre.gateway.LogisCostRate;
import com.daesung.sales.logistics.entity.LogisRateHistory;
import com.daesung.sales.logistics.entity.LogisRateSnapshot;
import com.daesung.sales.logistics.repository.LogisRateHistoryRepository;
import com.daesung.sales.logistics.repository.LogisRateSnapshotRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 물류비 단가 수정 이력을 남기는 **단 한 곳**. 9번 ② — 발주처 2026-12-02 확정.
 *
 * <p>‼️네 경로가 모두 이 서비스를 부른다 — 개별 수정 · 일괄 반영 · 작업구분 반영 · 회수 단가.
 * 경로마다 따로 쓰면 <b>경로마다 어긋난다</b>(레거시가 화면마다 재고 공식이 달랐던 그 방식).
 *
 * <p>★<b>바뀐 칸만</b> 남긴다 — 일곱 칸을 매번 다 남기면 읽을 수 없다.
 */
@Service
@RequiredArgsConstructor
public class LogisRateHistoryService {

    /** 출처 — 개별 수정(화면에서 한 줄). */
    public static final String SRC_MANUAL = "MANUAL";

    /** 출처 — 일괄 반영. */
    public static final String SRC_BULK = "BULK";

    /** 출처 — 작업구분 기준단가 반영. */
    public static final String SRC_WORK_TYPE = "WORK_TYPE";

    /** 출처 — 회수 단가(시행코드 0). */
    public static final String SRC_RETURN_RATE = "RETURN_RATE";

    /** 출처 — <b>사본 갱신</b>. 우리 앱을 거치지 않은 변경을 전·후 비교로 메운 줄. */
    public static final String SRC_REPLICA_REFRESH = "REPLICA_REFRESH";

    /** 칸 코드 → 한글 이름. 화면이 따로 번역하지 않도록 서버가 함께 내린다. */
    private static final Map<String, String> FIELD_NAMES = Map.of(
            "paper", "시험지단가",
            "omr", "OMR단가",
            "etc", "단행본단가",
            "label", "라벨단가",
            "basic", "기본작업비",
            "trade", "배송비",
            "bSpare", "여분포함",
            "packType", "작업구분");

    private final LogisRateHistoryRepository historyRepository;
    private final LogisRateSnapshotRepository snapshotRepository;
    private final CurrentAuditor currentAuditor;

    /** 시행코드 한 줄의 이력(시간 역순). 화면의 [이력] 버튼이 쓴다. */
    @Transactional(readOnly = true)
    public List<com.daesung.sales.logistics.dto.LogisRateHistoryRow> ofDtlCd(int dtlCd) {
        return historyRepository.findByDtlCdOrderByChangedAtDescIdDesc(dtlCd).stream()
                .map(com.daesung.sales.logistics.dto.LogisRateHistoryRow::from)
                .toList();
    }

    /**
     * 기간·시행코드·출처·묶음으로 보는 목록.
     *
     * <p>‼️페이징은 <b>SQL</b> 이다 — 일괄 한 번에 수백 줄이라 자바에서 걸러내면
     * 총 건수·페이지 수가 틀어진다.
     */
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<com.daesung.sales.logistics.dto.LogisRateHistoryRow>
            search(java.time.LocalDate from, java.time.LocalDate to, Integer dtlCd,
                   String source, String batchNo, org.springframework.data.domain.Pageable pageable) {
        LocalDateTime f = (from == null) ? null : from.atStartOfDay();
        LocalDateTime t = (to == null) ? null : to.atTime(23, 59, 59, 999_000_000);
        String src = (source == null || source.isBlank()) ? null : source.trim();
        String bn = (batchNo == null || batchNo.isBlank()) ? null : batchNo.trim();
        return historyRepository.search(f, t, dtlCd, src, bn, pageable)
                .map(com.daesung.sales.logistics.dto.LogisRateHistoryRow::from);
    }

    /** 일괄 묶음 요약 — 화면에서 접어 보이는 값. */
    @Transactional(readOnly = true)
    public List<com.daesung.sales.logistics.dto.LogisRateBatchRow> batches(
            java.time.LocalDate from, java.time.LocalDate to) {
        LocalDateTime f = (from == null) ? null : from.atStartOfDay();
        LocalDateTime t = (to == null) ? null : to.atTime(23, 59, 59, 999_000_000);
        List<com.daesung.sales.logistics.dto.LogisRateBatchRow> rows = new ArrayList<>();
        for (var b : historyRepository.batches(f, t)) {
            rows.add(new com.daesung.sales.logistics.dto.LogisRateBatchRow(
                    b.getBatchNo(), b.getSource(), sourceLabel(b.getSource()),
                    b.getChangedAt(), b.getChangedBy(), b.getRowCount()));
        }
        return rows;
    }

    /** 출처 한글 표기. {@code LogisRateHistoryRow} 와 같은 규칙을 한 곳에서 쓴다. */
    private static String sourceLabel(String source) {
        return switch (source == null ? "" : source) {
            case SRC_MANUAL -> "개별 수정";
            case SRC_BULK -> "일괄 반영";
            case SRC_WORK_TYPE -> "작업구분 반영";
            case SRC_RETURN_RATE -> "회수 단가";
            case SRC_REPLICA_REFRESH -> "사본 갱신";
            default -> source;
        };
    }

    /** 칸 하나의 한글 이름. 모르는 칸이면 코드를 그대로 쓴다(이력이 비는 것보다 낫다). */
    public static String fieldName(String fieldCode) {
        return FIELD_NAMES.getOrDefault(fieldCode, fieldCode);
    }

    /**
     * 시행코드 한 줄의 단가 변경을 남긴다. <b>바뀐 칸만</b> 줄이 생긴다.
     *
     * @param before 바꾸기 전 값. {@code null} 이면 신규라 보고 이력을 남기지 않는다
     *               — 「없던 것이 생겼다」는 단가 등록 이력이고, 되짚을 이전 값이 없다
     * @return 남긴 줄 수
     */
    @Transactional
    public int recordRateChange(int dtlCd, LogisCostRate before, int paper, int omr, int etc,
                                int label, int basic, int trade, int packType, String bSpare,
                                String source, String batchNo, String reason) {
        if (before == null) {
            return 0;
        }
        Map<String, String[]> diff = new LinkedHashMap<>();
        put(diff, "paper", before.paper(), paper);
        put(diff, "omr", before.omr(), omr);
        put(diff, "etc", before.etc(), etc);
        put(diff, "label", before.label(), label);
        put(diff, "basic", before.basic(), basic);
        put(diff, "trade", before.trade(), trade);
        put(diff, "packType", before.packtype(), packType);
        putText(diff, "bSpare", before.bSpare(), bSpare);
        if (diff.isEmpty()) {
            return 0;
        }
        String who = currentAuditor.username();
        List<LogisRateHistory> rows = new ArrayList<>();
        for (var e : diff.entrySet()) {
            rows.add(LogisRateHistory.of(dtlCd, null, before.productCode(), before.productName(),
                    e.getKey(), fieldName(e.getKey()), e.getValue()[0], e.getValue()[1],
                    source, batchNo, reason, who));
        }
        historyRepository.saveAll(rows);
        return rows.size();
    }

    /**
     * 회수 단가(시행코드 0) 변경. 회수는 시험지·OMR·단행본 <b>세 칸뿐</b>이다.
     */
    @Transactional
    public int recordReturnRateChange(LogisCostRate before, int paper, int omr, int etc,
                                      String reason) {
        if (before == null) {
            return 0;
        }
        Map<String, String[]> diff = new LinkedHashMap<>();
        put(diff, "paper", before.paper(), paper);
        put(diff, "omr", before.omr(), omr);
        put(diff, "etc", before.etc(), etc);
        if (diff.isEmpty()) {
            return 0;
        }
        String who = currentAuditor.username();
        List<LogisRateHistory> rows = new ArrayList<>();
        for (var e : diff.entrySet()) {
            rows.add(LogisRateHistory.of(0, null, null, "회수 단가",
                    e.getKey(), fieldName(e.getKey()), e.getValue()[0], e.getValue()[1],
                    SRC_RETURN_RATE, null, reason, who));
        }
        historyRepository.saveAll(rows);
        return rows.size();
    }

    /**
     * 우리 상품 단가 행(product_logis_rate)의 변경. DSRE 시행코드가 없는 축이다.
     *
     * <p>‼️DSRE 쪽과 <b>따로 남긴다</b> — 두 축은 값이 갈릴 수 있고(개별 수정한 행은
     * 일괄반영이 건너뛴다), 한 줄로 합치면 어느 쪽이 바뀐 것인지 알 수 없게 된다.
     */
    @Transactional
    public int recordProductRateChange(Long productId, String productCode, String productName,
                                       Map<String, String[]> diff, String source,
                                       String batchNo, String reason) {
        if (diff == null || diff.isEmpty()) {
            return 0;
        }
        String who = currentAuditor.username();
        List<LogisRateHistory> rows = new ArrayList<>();
        for (var e : diff.entrySet()) {
            rows.add(LogisRateHistory.of(null, productId, productCode, productName,
                    e.getKey(), fieldName(e.getKey()), e.getValue()[0], e.getValue()[1],
                    source, batchNo, reason, who));
        }
        historyRepository.saveAll(rows);
        return rows.size();
    }

    /**
     * 사본 갱신 <b>전</b> 단가 전량을 찍는다.
     *
     * <p>‼️사본 갱신은 우리 앱을 거치지 않아 아무 기록도 남지 않는다 —
     * 갱신 절차에서 이걸 먼저 부르고, 갱신 뒤 {@link #diffAgainstLatestSnapshot} 을 부른다.
     *
     * @return [찍은 줄 수]와 찍은 시각
     */
    @Transactional
    public SnapshotResult takeSnapshot(List<LogisCostRate> current) {
        LocalDateTime at = LocalDateTime.now();
        String who = currentAuditor.username();
        List<LogisRateSnapshot> rows = new ArrayList<>();
        for (LogisCostRate r : current) {
            rows.add(LogisRateSnapshot.of(at, who, r.dtlCd(), r.paper(), r.omr(), r.etc(),
                    r.label(), r.basic(), r.trade(), r.packtype(), r.bSpare()));
        }
        snapshotRepository.saveAll(rows);
        return new SnapshotResult(at, rows.size());
    }

    /**
     * 가장 최근 스냅샷과 <b>지금 값</b>을 비교해 달라진 줄만 「사본 갱신」으로 남긴다.
     *
     * <p>★사라진 시행코드도 남긴다 — 사본 갱신으로 단가 줄이 통째로 없어지는 일이
     * 실제로 있었다(시행코드 1006 · 3566). 그때 {@code newValue} 는 비운다.
     *
     * @return 남긴 줄 수와 비교 대상 수
     */
    @Transactional
    public DiffResult diffAgainstLatestSnapshot(List<LogisCostRate> current, String reason) {
        LocalDateTime at = snapshotRepository.latestTakenAt().orElse(null);
        if (at == null) {
            return new DiffResult(null, 0, 0, 0, 0);
        }
        Map<Integer, LogisRateSnapshot> before = new LinkedHashMap<>();
        for (LogisRateSnapshot s : snapshotRepository.findByTakenAt(at)) {
            before.put(s.getDtlCd(), s);
        }
        Map<Integer, LogisCostRate> now = new LinkedHashMap<>();
        for (LogisCostRate r : current) {
            now.put(r.dtlCd(), r);
        }
        String who = currentAuditor.username();
        String batch = "REFRESH-" + at.toString().replace(':', '-');
        List<LogisRateHistory> rows = new ArrayList<>();
        int changed = 0;
        int vanished = 0;

        for (var e : before.entrySet()) {
            LogisRateSnapshot b = e.getValue();
            LogisCostRate n = now.get(e.getKey());
            if (n == null) {
                vanished++;
                rows.add(LogisRateHistory.of(b.getDtlCd(), null, null, null,
                        "row", "단가 줄 자체", "있음", null,
                        SRC_REPLICA_REFRESH, batch, reason, who));
                continue;
            }
            Map<String, String[]> diff = new LinkedHashMap<>();
            put(diff, "paper", b.getPaper(), n.paper());
            put(diff, "omr", b.getOmr(), n.omr());
            put(diff, "etc", b.getEtc(), n.etc());
            put(diff, "label", b.getLabel(), n.label());
            put(diff, "basic", b.getBasic(), n.basic());
            put(diff, "trade", b.getTrade(), n.trade());
            put(diff, "packType", b.getPacktype(), n.packtype());
            putText(diff, "bSpare", b.getBSpare(), n.bSpare());
            if (diff.isEmpty()) {
                continue;
            }
            changed++;
            for (var f : diff.entrySet()) {
                rows.add(LogisRateHistory.of(b.getDtlCd(), null, n.productCode(), n.productName(),
                        f.getKey(), fieldName(f.getKey()), f.getValue()[0], f.getValue()[1],
                        SRC_REPLICA_REFRESH, batch, reason, who));
            }
        }
        int appeared = 0;
        for (var e : now.entrySet()) {
            if (!before.containsKey(e.getKey())) {
                appeared++;
                rows.add(LogisRateHistory.of(e.getKey(), null, e.getValue().productCode(),
                        e.getValue().productName(), "row", "단가 줄 자체", null, "생김",
                        SRC_REPLICA_REFRESH, batch, reason, who));
            }
        }
        historyRepository.saveAll(rows);
        return new DiffResult(at, before.size(), changed, vanished, appeared);
    }

    private static void put(Map<String, String[]> diff, String field, int before, int now) {
        if (before != now) {
            diff.put(field, new String[]{String.valueOf(before), String.valueOf(now)});
        }
    }

    private static void putText(Map<String, String[]> diff, String field, String before, String now) {
        String b = (before == null) ? "" : before.trim();
        String n = (now == null) ? "" : now.trim();
        if (!b.equals(n)) {
            diff.put(field, new String[]{b.isEmpty() ? null : b, n.isEmpty() ? null : n});
        }
    }

    /** 스냅샷 결과. */
    public record SnapshotResult(LocalDateTime takenAt, int rows) {
    }

    /** 사본 갱신 비교 결과. */
    public record DiffResult(LocalDateTime snapshotTakenAt, int compared, int changedRows,
                             int vanishedRows, int appearedRows) {
    }
}
