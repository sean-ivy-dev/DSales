package com.daesung.sales.material.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 자재 분류 선택지 한 줄. 9번 ① — 발주처 2026-12-02 확정.
 *
 * <p>★<b>도서 분류를 그대로</b> 쓴다(자재 전용 분류표를 따로 만들지 않는다) +
 * 맨 위에 <b>「공통」</b>. 근거: 11/30 에 드린 선택지 목록 666개가 도서 분류 그대로였고
 * 발주처가 "그대로 · 맨 위에 공통 추가"로 확정.
 */
@com.fasterxml.jackson.annotation.JsonInclude(
        com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
@Schema(description = "자재 분류 선택지")
public record MaterialCategoryOption(

        @Schema(description = "분류코드. 공통은 COMMON", example = "S2027A") String catCode,

        @Schema(description = "분류명", example = "2027 더프") String catName,

        @Schema(description = """
                그 분류에 달린 **도서 수**. 담당자가 고를 때 어느 분류가 실제로 쓰이는지
                가늠하는 값이다. 「공통」은 도서가 없으므로 0.""")
        long productCount,

        @Schema(description = "분류코드에서 읽은 연도. 없으면 비어 있다", example = "2027")
        Integer year
) {
}
