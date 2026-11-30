package com.daesung.sales.school.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 학교관리 DSRE 동기화 결과 요약(35p). */
@Schema(description = "학교 동기화 결과")
public record SchoolSyncResult(

        @Schema(description = "DSRE에서 읽은 매핑 행 수", example = "1520")
        int fetched,

        @Schema(description = "신규 추가된 학교 수", example = "12")
        int added,

        @Schema(description = "기존 행 갱신 수(DSRE 관리 필드만 덮어씀)", example = "1508")
        int updated,

        @Schema(description = "DSRE2에서 사라져 미사용 처리된 수(삭제 아님)", example = "3")
        int deactivated,

        /**
         * ‼️<b>「건드리지 않은 수」가 아니다</b> — 출처가 「전용」인 행의 <b>전체 개수</b>다.
         *
         * <p>동기화는 출처를 보지 않는다. {@code (거래처코드 + 학교코드)} 가 DSRE 와 맞으면
         * <b>전용 행도 DSRE 값으로 덮어쓴다</b>(거래처명·도시·지역·학교명·학교Y/N).
         * 그래서 이 수와 {@code updated} 는 <b>겹친다</b> —
         * 운영 실측(2026-11-28): 읽음 4,933 = 갱신 4,913 + 추가 20,
         * 출처가 DSRE 인 행은 170 뿐이므로 <b>갱신분의 최소 4,743 건이 전용 행</b>이었다.
         *
         * <p>예전 이름 {@code keptManual}(「수기유지」)이 <b>「이번에 안 건드렸다」로 읽혀</b>
         * 발주처가 "가져오기를 해도 4,860건은 안 바뀌는 것이냐"고 물었다(2026-11-30).
         * 이름이 사실과 달라 생긴 오해라 <b>「전용 행 수」로 바꿨다.</b>
         */
        @Schema(description = "출처가 '매출프로그램 전용'인 행의 전체 개수. "
                + "‼️이번에 건드리지 않았다는 뜻이 아니다 — 전용 행도 DSRE 값으로 갱신된다. "
                + "갱신되지 않는 것은 거래처구분·학교/학원구분·메모 세 칸뿐이다", example = "4860")
        int manualRows,

        @Schema(description = "거래처 마스터(tbl_cust_info)에 없어 거래처명·도시·지역이 빈 채로 들어온 행 수. "
                + "0이 아니면 DSRE2 쪽 고아 매핑이므로 데이터 정합 확인 대상", example = "32")
        int missingPartnerInfo
) {
}
