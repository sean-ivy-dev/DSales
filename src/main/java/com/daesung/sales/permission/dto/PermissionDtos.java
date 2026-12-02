package com.daesung.sales.permission.dto;

import com.daesung.sales.auth.entity.Role;
import com.daesung.sales.permission.entity.ScreenPermission;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** 권한 관리 화면(관리자 전용) DTO 모음. */
public final class PermissionDtos {

    private PermissionDtos() {
    }

    @Schema(name = "ScreenPermissionRow", description = "화면 하나의 역할별 권한")
    public record ScreenRow(
            @Schema(description = "화면 id") Long screenId,
            @Schema(description = "화면 코드") String code,
            @Schema(description = "화면명") String name,
            @Schema(description = "메뉴그룹") String menuGroup,
            @Schema(description = "역할별 권한(ADMIN/SALES/LOGISTICS/FINANCE)")
            List<RolePermission> roles
    ) {
    }

    /**
     * ‼️<b>이 줄만 null 칸도 내린다.</b> 전역 Jackson 설정이 {@code NON_NULL} 이라
     * 「바꾼 사람」이 비어 있으면 <b>칸이 응답에서 통째로 빠졌다</b> —
     * 프론트가 「칸이 없다」로 보고 올렸다(PM 2026-12-02 ①).
     *
     * <p>빈 값에도 뜻이 있다(= 사람이 손댄 적 없음 · 배포 기본값)이므로 칸은 항상 나와야 한다.
     * 전역 설정은 건드리지 않는다 — 다른 API 응답이 다 같이 커진다.
     */
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
    @Schema(name = "RolePermission")
    public record RolePermission(
            @Schema(description = "역할") Role role,
            @Schema(description = "권한 NONE(–)/READ(◐)/WRITE(○)") ScreenPermission permission,
            @Schema(description = "표기(–/◐/○)") String mark,
            @Schema(description = """
                    **마지막으로 바꾼 사람.** 비어 있으면 **사람이 손댄 적이 없다**는 뜻이다 —
                    배포(마이그레이션)로 들어간 기본값이다.
                    ‼️「영업 × 매출 = 조회」가 **누가 바꿨나」로 올라왔을 때, 이 칸이 비어 있어
                    배포로 바뀐 것임을 알 수 있었다(V92, 2026-10-23). 화면에 보여 주면
                    같은 질문이 다시 오지 않는다(PM 2026-12-02).""")
            String updatedBy,
            @Schema(description = "마지막으로 바뀐 때") java.time.LocalDateTime updatedAt
    ) {
    }

    @Schema(name = "PermissionUpdateRequest", description = "역할×화면 권한 변경")
    public record UpdateRequest(
            @Schema(description = "역할", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull Role role,
            @Schema(description = "화면 id", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull Long screenId,
            @Schema(description = "권한 NONE/READ/WRITE", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull ScreenPermission permission
    ) {
    }

    /**
     * 로그인한 본인의 권한 전체. 프론트가 <b>메뉴를 그리는 근거</b>다.
     *
     * <p>★화면명·메뉴그룹까지 함께 준다. 코드만 주면 프론트가 화면 이름표를 따로 들고 있어야 하고,
     * 관리자가 화면을 추가하면 그 표를 또 고쳐야 한다 — 관리자 설정이 바로 반영되게 하려는
     * 목적과 어긋난다.
     */
    @Schema(name = "MyPermissions", description = "본인 권한(메뉴 렌더링용)")
    public record MyPermissions(
            @Schema(description = "역할") Role role,
            @Schema(description = "화면별 권한") List<MyScreen> screens,
            @Schema(description = "마감확정 권한") boolean periodLock,
            @Schema(description = "마감해제 권한") boolean periodUnlock
    ) {
    }

    @Schema(name = "MyScreenPermission")
    public record MyScreen(
            @Schema(description = "화면 코드") String code,
            @Schema(description = "권한 NONE(–)/READ(◐)/WRITE(○)") ScreenPermission permission,
            @Schema(description = "표기(–/◐/○)") String mark,
            @Schema(description = "화면명") String name,
            @Schema(description = "메뉴그룹") String menuGroup
    ) {
    }

    @Schema(name = "UserFlagRow", description = "사용자 개별 권한(3단계)")
    public record UserFlagRow(
            @Schema(description = "사용자 id") Long userId,
            @Schema(description = "로그인 id") String username,
            @Schema(description = "성명") String name,
            @Schema(description = "역할") Role role,
            @Schema(description = "마감확정 권한") boolean periodLock,
            @Schema(description = "마감해제 권한") boolean periodUnlock,
            @Schema(description = "사용 여부 — false면 로그인이 막힌 계정") boolean active
    ) {
    }

    @Schema(name = "UserFlagUpdateRequest", description = "사용자 개별 권한 변경")
    public record UserFlagRequest(
            @Schema(description = "권한 키 PERIOD_LOCK/PERIOD_UNLOCK",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull String flagKey,
            @Schema(description = "부여 여부", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull Boolean granted
    ) {
    }
}
