-- 조립·해체 진행현황을 물류에 연다 (PM 2026-12-02 묶음①)
--
-- ‼️물류 계정이 [물류/작업 > 조립·해체 진행 현황]을 못 열었다(11/30 점검표).
--   그 화면이 부르는 `/sales/round-work-status` 가 `매출/출고반품조회` 칸(물류 없음)으로
--   떨어지기 때문이다. 세트를 조립·해체하는 것은 **물류 일**이라 현황을 봐야 한다.
--
-- ★`/stock/bom-work-status`(같은 성격의 새 경로)는 `입고/대체등록` 칸이라 **이미 열려 있다**.
--   화면이 어느 쪽을 부르든 되도록 이쪽도 연다.
--
-- ★`sort_order` 54 — `/sales/**`(60)보다 앞서고 반품가능내역(55)과 겹치지 않는다.
-- ‼️패턴 둘(`/…` 와 `/…/**`) — 하나만 넣으면 맨 경로가 넓은 칸으로 떨어진다.
-- ‼️역할은 4종뿐이다(ADMIN/FINANCE/LOGISTICS/SALES).

INSERT IGNORE INTO menu_screen (code, name, menu_group, path_pattern, sort_order, created_at) VALUES
  ('ROUND_WORK',     '조립·해체 진행현황', 'SALES', '/sales/round-work-status',    54, NOW()),
  ('ROUND_WORK_SUB', '조립·해체 진행현황', 'SALES', '/sales/round-work-status/**', 54, NOW());

INSERT IGNORE INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT 'ADMIN', ms.id, 'WRITE', NOW()
  FROM menu_screen ms WHERE ms.code IN ('ROUND_WORK', 'ROUND_WORK_SUB');

INSERT IGNORE INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT r.role, ms.id, 'READ', NOW()
  FROM menu_screen ms
  CROSS JOIN (SELECT 'FINANCE' AS role UNION ALL SELECT 'SALES'
              UNION ALL SELECT 'LOGISTICS') r
 WHERE ms.code IN ('ROUND_WORK', 'ROUND_WORK_SUB');
