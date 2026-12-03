package com.daesung.sales.material.dto;

import com.daesung.sales.material.entity.Material;
import com.daesung.sales.product.entity.MaterialType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * ‼️<b>이 줄만 null 칸도 내린다.</b> 전역 Jackson 설정이 {@code NON_NULL} 이라
 * 분류를 고르지 않은 자재는 <b>칸이 응답에서 통째로 빠졌다</b> —
 * 프론트가 「칸이 없다」로 보고 올렸다(2026-12-03).
 *
 * <p><b>분류가 빈 것이 정상 상태</b>다(기존 자재 54종은 빈 칸으로 두기로 발주처가 확정).
 * 그러니 칸은 늘 나와야 하고, 화면은 빈 값을 「미지정」으로 그리면 된다.
 *
 * <p>★어제 권한 「바꾼 사람」에서 같은 일을 겪고 고쳤는데, 새 칸을 더하면서
 * <b>같은 함정에 다시 빠졌다</b>. 비울 수 있는 칸을 새로 더할 때는 이걸 먼저 보라.
 */
@com.fasterxml.jackson.annotation.JsonInclude(
        com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
/** 자재 마스터 한 건. */
public record MaterialResponse(

        @Schema(description = "자재 id") Long id,
        @Schema(description = "자재코드") String code,
        @Schema(description = "자재명") String name,
        @Schema(description = "자재구분") MaterialType materialType,
        @Schema(description = "자재구분 표기") String materialTypeName,
        @Schema(description = """
                물류 작업비 단가 키. 해설지(ANSWER_SHEET)는 **시험지(EXAM_PAPER)** 로 접힌다 —
                해설지 단가는 신설하지 않는다는 발주처 확정 때문이다.""")
        MaterialType rateKey,
        @Schema(description = "분류코드. 고르지 않았으면 비어 있다(기존 자재는 빈 칸이 정상)") String catCode,
        @Schema(description = "분류명. 공통 자재는 「공통」") String catName,
        @Schema(description = "사용여부") boolean useYn,
        @Schema(description = "비고") String memo
) {
    private static String label(MaterialType t) {
        return switch (t) {
            case EXAM_PAPER -> "시험지";
            case ANSWER_SHEET -> "해설지";
            case OMR -> "OMR";
            case LABEL -> "라벨";
            case BOOK -> "단행본";
            case ETC -> "기타";
        };
    }

    public static MaterialResponse from(Material m) {
        return new MaterialResponse(m.getId(), m.getCode(), m.getName(), m.getMaterialType(),
                label(m.getMaterialType()), m.getMaterialType().rateKey(),
                m.getCatCode(), m.getCatName(), m.isUseYn(), m.getMemo());
    }
}
