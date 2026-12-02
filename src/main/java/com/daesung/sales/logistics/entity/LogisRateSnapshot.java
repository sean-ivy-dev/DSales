package com.daesung.sales.logistics.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사본 갱신 전 단가를 찍어 두는 한 줄. 9번 ② 뒷부분 — 발주처 2026-12-02 확정.
 *
 * <p>‼️<b>사본 갱신은 우리 앱을 거치지 않는다</b> — DSRE2 사본을 운영 덤프로 통째로
 * 갈아끼우므로 그 순간 아무 기록도 남지 않는다. 시행코드 1006 · 3566 이 소리 없이
 * 되돌아간 것이 그래서다.
 *
 * <p>갱신 절차에서 <b>전·후로 두 번</b> 불러 달라진 줄만
 * {@link LogisRateHistory} 에 「사본 갱신」으로 남긴다.
 */
@Entity
@Table(name = "logis_rate_snapshot")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LogisRateSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 찍은 시각. <b>같은 시각이 한 묶음</b>이다. */
    @Column(name = "taken_at", nullable = false)
    private LocalDateTime takenAt;

    @Column(name = "taken_by", length = 60)
    private String takenBy;

    @Column(name = "dtl_cd", nullable = false)
    private int dtlCd;

    @Column(nullable = false)
    private int paper;

    @Column(nullable = false)
    private int omr;

    @Column(nullable = false)
    private int etc;

    @Column(nullable = false)
    private int label;

    @Column(nullable = false)
    private int basic;

    @Column(nullable = false)
    private int trade;

    @Column(nullable = false)
    private int packtype;

    /** 여분포함(Y/N). ‼️엔티티 String ↔ CHAR(1) 은 스키마 검증에 걸려 VARCHAR(1) 로 둔다. */
    @Column(name = "b_spare", length = 1)
    private String bSpare;

    public static LogisRateSnapshot of(LocalDateTime takenAt, String takenBy, int dtlCd,
                                       int paper, int omr, int etc, int label,
                                       int basic, int trade, int packtype, String bSpare) {
        LogisRateSnapshot s = new LogisRateSnapshot();
        s.takenAt = takenAt;
        s.takenBy = takenBy;
        s.dtlCd = dtlCd;
        s.paper = paper;
        s.omr = omr;
        s.etc = etc;
        s.label = label;
        s.basic = basic;
        s.trade = trade;
        s.packtype = packtype;
        s.bSpare = bSpare;
        return s;
    }
}
