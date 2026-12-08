-- 예약발송 화면 권한. 근거: V143 로 만든 예약발송 API 를 권한표에 올린다.
--
-- ‼️권한표에 **안 올라간 경로는 쓰기가 막힌다**(조회만 인증으로 허용).
--   이 줄이 없으면 예약 등록·수정·취소가 전 역할 403 이다.
--
-- ★지금은 **관리자만** 연다. 연구소 명단(12/12)을 받으면 「예약」 역할을 새로 만들고
--   그 역할에 이 화면만 열 예정이다(PM 확정 2026-12-08).
--   ‼️그때 역할을 추가하려면 **코드의 역할 목록(enum)을 먼저 늘려 함께 배포**해야 한다 —
--     권한표에만 없는 역할명을 넣으면 권한표를 읽다가 터져 **모든 사용자의 모든 요청이 실패**한다.
--
-- ★패턴을 **정확한 경로와 `/**` 두 줄로** 둔다(V133·V134 와 같은 규율) —
--   `/a/**` 가 `/a` 를 받아 주는지에 기대지 않는다. 추측으로 두면 403 이 조용히 남는다.
INSERT INTO menu_screen (code, name, menu_group, path_pattern, sort_order, created_at) VALUES
  ('SEND_RESERVATION',     '예약발송', 'ORDER', '/send-reservations',    70, NOW()),
  ('SEND_RESERVATION_SUB', '예약발송', 'ORDER', '/send-reservations/**', 70, NOW());

-- 관리자 — 쓰기
INSERT INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT 'ADMIN', ms.id, 'WRITE', NOW()
  FROM menu_screen ms
 WHERE ms.code IN ('SEND_RESERVATION', 'SEND_RESERVATION_SUB');

-- 나머지 세 역할 — 닫힘.
-- ‼️표에 없어도 닫힘이 기본이지만 **명시해 둔다** — 「왜 재무는 줄이 없지?」를 나중에 묻지 않게.
INSERT INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT r.role, ms.id, 'NONE', NOW()
  FROM menu_screen ms
  CROSS JOIN (SELECT 'FINANCE' AS role UNION ALL SELECT 'LOGISTICS'
              UNION ALL SELECT 'SALES') r
 WHERE ms.code IN ('SEND_RESERVATION', 'SEND_RESERVATION_SUB');
