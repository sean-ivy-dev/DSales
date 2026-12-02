package com.daesung.sales.logistics.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/**
 * 일괄 묶음 한 줄 — 「2026-11-23 일괄 반영(312줄)」로 접어 보이게 하는 값(9번 ②).
 *
 * <p>‼️일괄 반영 한 번에 수백 줄이 생긴다. 이 요약이 없으면 이력 목록이 일괄분으로
 * 뒤덮여 개별 수정이 묻힌다.
 */
@Schema(description = "단가 수정 이력 — 일괄 묶음 요약")
public record LogisRateBatchRow(

        @Schema(description = "묶음 번호") String batchNo,
        @Schema(description = "출처") String source,
        @Schema(description = "출처 표기") String sourceName,
        @Schema(description = "반영 시각(묶음에서 가장 이른 것)") LocalDateTime changedAt,
        @Schema(description = "반영한 사람") String changedBy,
        @Schema(description = "그 묶음의 이력 줄 수") long rowCount
) {
}
