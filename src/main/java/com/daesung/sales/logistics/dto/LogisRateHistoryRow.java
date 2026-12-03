package com.daesung.sales.logistics.dto;

import com.daesung.sales.logistics.entity.LogisRateHistory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/** 물류비 단가 수정 이력 한 줄(9번 ②). */
/**
 * ‼️<b>null 칸도 내린다.</b> 전역 설정이 {@code NON_NULL} 인데, 이 줄은
 * <b>어느 축의 변경인지가 null 로 구분된다</b> — {@code dtlCd} 가 비면 우리 상품 단가,
 * {@code productId} 가 비면 DSRE 시행 단가다. 칸이 빠지면 화면이 축을 가릴 수 없다.
 */
@com.fasterxml.jackson.annotation.JsonInclude(
        com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
@Schema(description = "단가 수정 이력 한 줄")
public record LogisRateHistoryRow(

        @Schema(description = "이력 id") Long id,
        @Schema(description = "DSRE 시행코드. 0=회수단가. 우리 상품 단가만 바뀐 줄은 비어 있다") Integer dtlCd,
        @Schema(description = "우리 상품 id(상품 단가 축일 때)") Long productId,
        @Schema(description = "상품코드(찍어 둔 값)") String productCode,
        @Schema(description = "상품명(찍어 둔 값)") String productName,
        @Schema(description = "바뀐 칸 코드") String fieldCode,
        @Schema(description = "바뀐 칸 이름(시험지단가 등)") String fieldName,
        @Schema(description = "이전 값") String oldValue,
        @Schema(description = "바뀐 값") String newValue,
        @Schema(description = """
                출처 — MANUAL(개별) · BULK(일괄) · WORK_TYPE(작업구분반영) ·
                RETURN_RATE(회수) · **REPLICA_REFRESH(사본 갱신)**""")
        String source,
        @Schema(description = "출처 표기") String sourceName,
        @Schema(description = "일괄 묶음 번호. 화면에서 접어 보이는 키") String batchNo,
        @Schema(description = "사유(선택)") String reason,
        @Schema(description = "바뀐 시각") LocalDateTime changedAt,
        @Schema(description = "바꾼 사람") String changedBy
) {
    /** 출처 한글 표기. 화면이 따로 번역하지 않도록 서버가 함께 내린다. */
    private static String sourceLabel(String source) {
        return switch (source == null ? "" : source) {
            case "MANUAL" -> "개별 수정";
            case "BULK" -> "일괄 반영";
            case "WORK_TYPE" -> "작업구분 반영";
            case "RETURN_RATE" -> "회수 단가";
            case "REPLICA_REFRESH" -> "사본 갱신";
            default -> source;
        };
    }

    public static LogisRateHistoryRow from(LogisRateHistory h) {
        return new LogisRateHistoryRow(h.getId(), h.getDtlCd(), h.getProductId(),
                h.getProductCode(), h.getProductName(), h.getFieldCode(), h.getFieldName(),
                h.getOldValue(), h.getNewValue(), h.getSource(), sourceLabel(h.getSource()),
                h.getBatchNo(), h.getReason(), h.getChangedAt(), h.getChangedBy());
    }
}
