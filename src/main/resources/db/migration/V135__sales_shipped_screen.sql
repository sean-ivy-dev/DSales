-- 출고/반품 조회를 **매출 조회와 다른 권한 칸**으로 가른다.
--
-- 왜 — 발주처 2026-11-30: 「물류에는 출고/반품 조회만 열리고 통합 매출 조회는 열리지 않게」.
--   그런데 두 화면이 **같은 경로**(`/sales`)를 쓰고 파라미터 하나로만 갈려,
--   사용자/권한 관리에서 출고/반품 조회를 켜면 **통합 매출 조회까지 함께 켜졌다.**
--   권한은 경로로 판정하므로 **전용 경로**(`/sales/shipped`)를 만들고 그 칸을 따로 둔다.
--
-- ‼️`sort_order` 는 **58** — `SALES`(/sales/**, 60) 보다 **앞**이라 먼저 걸린다.
--   RETURN_INBOUND(56) 뒤, SALES(60) 앞이다. 순서가 뒤집히면 `/sales/**` 가 먼저 먹어
--   이 칸이 **아무 일도 하지 않는다.**
--
-- ‼️패턴을 **두 줄**로 둔다 — `/sales/shipped`(목록 자신)와 `/sales/shipped/**`(묶음합계·엑셀).
--   `/**` 하나만 두면 목록 경로 자신이 안 걸려 `SALES` 로 떨어진다(RETURN_INBOUND 도 같은 이유로 두 줄이다).
INSERT INTO menu_screen (code, name, menu_group, path_pattern, sort_order, created_at) VALUES
  ('SALES_SHIPPED',     '출고/반품조회', 'SALES', '/sales/shipped',    58, NOW()),
  ('SALES_SHIPPED_SUB', '출고/반품조회', 'SALES', '/sales/shipped/**', 58, NOW());

-- 권한 기본값 — 매출 조회(SALES)와 같되 **물류만 조회로 연다.**
--   ‼️물류는 `SALES` 칸이 '없음' 그대로다. 이 칸만 열린다(발주처 요구 그대로).
--   ★등록·수정이 없는 조회 전용 화면이라 아무도 '등록' 을 받지 않는다 — 관리자만 WRITE.
INSERT INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT r.role, m.id,
       CASE r.role
         WHEN 'ADMIN'     THEN 'WRITE'
         WHEN 'FINANCE'   THEN 'READ'
         WHEN 'LOGISTICS' THEN 'READ'
         ELSE 'READ'
       END, NOW()
  FROM menu_screen m
  CROSS JOIN (SELECT 'ADMIN' AS role UNION ALL SELECT 'FINANCE'
              UNION ALL SELECT 'LOGISTICS' UNION ALL SELECT 'SALES') r
 WHERE m.code IN ('SALES_SHIPPED', 'SALES_SHIPPED_SUB');
