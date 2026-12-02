-- 거래명세서를 **출고/반품 조회와 같은 칸**으로 (PM 2026-12-01 2번)
--
-- ‼️물류가 작업요청서에서 **거래명세서 미리보기**를 누르면 403 이었다.
--   그 조회(`/sales/transaction-statement*`)가 `매출/출고반품조회` 칸(`/sales/**`)으로
--   판정되는데 물류는 그 칸이 **없음**이기 때문이다.
--
-- ★발주처가 **출고/반품 조회를 금액까지 물류에 보이기로** 했으므로(12/01)
--   거래명세서도 **같은 기준**이다 — 물류 **조회**.
--
-- ★`sort_order` 57 — `/sales/**`(60)보다 앞서고, 반품입고등록(56)·출고/반품조회(58)와
--   겹치지 않는 자리다.
-- ‼️패턴을 **둘** 넣는다 — `/sales/transaction-statement` 와 `/…/**`.
--   하나만 넣으면 맨 경로가 넓은 칸으로 떨어진다(V134·V135 에서 겪은 그 문제).
--
-- ‼️역할은 4종뿐이다(ADMIN/FINANCE/LOGISTICS/SALES).

-- ‼️**멱등하게 넣는다**(INSERT IGNORE). 물류가 거래명세서를 못 찍어 발송준비중으로
--   넘기지 못하는 상황이라, 배포를 기다리지 않고 **운영 DB에 같은 행을 먼저 넣을 수 있다**
--   (권한은 DB 표라 배포 없이 즉시 먹는다). 그때 이 파일이 나중에 올라가면
--   `uq_menu_screen_code` 에 걸려 **배포가 통째로 깨진다** — 그래서 IGNORE 로 둔다.
INSERT IGNORE INTO menu_screen (code, name, menu_group, path_pattern, sort_order, created_at) VALUES
  ('TRANSACTION_STATEMENT',     '거래명세서', 'SALES', '/sales/transaction-statement',    57, NOW()),
  ('TRANSACTION_STATEMENT_SUB', '거래명세서', 'SALES', '/sales/transaction-statement/**', 57, NOW());

-- 관리자는 쓰기(관리자 권한은 낮추지 않는다 — PermissionService 규칙).
INSERT IGNORE INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT 'ADMIN', ms.id, 'WRITE', NOW()
  FROM menu_screen ms
 WHERE ms.code IN ('TRANSACTION_STATEMENT', 'TRANSACTION_STATEMENT_SUB');

-- 재무·영업은 종전 `/sales/**` 와 같은 조회, 물류는 **여기서 새로 열린다**.
INSERT IGNORE INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT r.role, ms.id, 'READ', NOW()
  FROM menu_screen ms
  CROSS JOIN (SELECT 'FINANCE' AS role UNION ALL SELECT 'SALES'
              UNION ALL SELECT 'LOGISTICS') r
 WHERE ms.code IN ('TRANSACTION_STATEMENT', 'TRANSACTION_STATEMENT_SUB');
