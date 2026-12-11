-- 「발송」 역할 신설 (PM 확정 2026-12-09 · (가)안 승인 2026-12-11).
--
-- ★왜 새 역할인가 — 연구소는 DSRE 아이디 하나(dsmaster)를 여러 분이 함께 쓴다.
--   그 계정이 예약발송만 쓸 수 있어야 하는데, 기존 역할 중 그만큼만 가진 것이 없다.
--   ‼️기존 역할을 빌려 쓰면(예: 물류) **물류 화면 전부가 열린다.**
--
-- ★안전한 이유 — 권한표에 줄이 없는 조합은 **NONE(거부)** 이다(PermissionResolver).
--   그래서 아래에서 예약발송 두 화면에만 주면 **그 외 전부 막힌다.**
ALTER TABLE app_user DROP CHECK app_user_chk_1;

-- ‼️VIEWER 를 그대로 남긴다 — enum 에서는 지웠지만(Role.java), 옛 줄이 하나라도 있으면
--   빼는 순간 이 문장이 실패한다. 제약은 넓게 두고 **코드가 좁힌다**.
ALTER TABLE app_user
    ADD CONSTRAINT app_user_chk_1
        CHECK (role IN ('ADMIN','FINANCE','LOGISTICS','SALES','VIEWER','SEND'));

-- 「발송」 역할에 예약발송 두 화면만 쓰기 권한.
INSERT INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT 'SEND', ms.id, 'WRITE', NOW()
  FROM menu_screen ms
 WHERE ms.code IN ('SEND_RESERVATION', 'SEND_RESERVATION_SUB');
