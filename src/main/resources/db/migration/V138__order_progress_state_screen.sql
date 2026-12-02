-- [선택 건 상태변경]만 물류에 연다 (발주처 2026-12-01 승인)
--
-- ‼️물류가 2027 주문을 「상품준비중」으로 넘겨야 작업요청서에 올라온다.
--   그런데 그 동작(`POST /orders/progress-state`)이 `주문조회/출고등록` 칸(`/orders/**`)에 있어,
--   그 칸을 물류에 열면 **셋이 함께** 열린다.
--     · [선택 건 상태변경]   우리 DB      ← 필요한 것
--     · [주문 삭제]          우리 DB      ‼️열 생각이 없었다
--     · DSRE 사본 상태 변경  **사본**     ‼️열 생각이 없었다
--
-- → 그 동작 하나만 **별도 칸**으로 떼어 연다. `/orders/**` 는 그대로 둔다.
--
-- ★`sort_order` 18 — `/orders/**`(20)보다 **앞서야** 이 칸으로 판정된다.
--   `/orders/branches/**`(15)보다는 뒤라 지사목록은 그대로 제 칸을 쓴다.
--
-- ‼️역할은 4종뿐이다(ADMIN/FINANCE/LOGISTICS/SALES). 없는 역할명을 넣으면
--   권한표를 읽을 때 enum 변환이 터져 **모든 사용자의 모든 요청이 500** 이 된다(V80 주석).

-- ‼️멱등하게 둔다 — 급하면 운영 DB에 같은 행을 먼저 넣을 수 있다(V139 주석 참고).
INSERT IGNORE INTO menu_screen (code, name, menu_group, path_pattern, sort_order, created_at)
VALUES ('ORDER_PROGRESS', '주문 상태변경', 'ORDER', '/orders/progress-state', 18, NOW());

-- 관리자·영업은 종전 `/orders/**` 와 같은 쓰기. 물류는 **여기서 새로 열린다**.
INSERT IGNORE INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT r.role, m.id, 'WRITE', NOW()
  FROM menu_screen m
  CROSS JOIN (SELECT 'ADMIN' AS role UNION ALL SELECT 'SALES'
              UNION ALL SELECT 'LOGISTICS') r
 WHERE m.code = 'ORDER_PROGRESS';

-- 재무는 종전과 같이 비노출(`/orders/**` 재무 = NONE).
INSERT IGNORE INTO role_screen_permission (role, screen_id, permission, updated_at)
SELECT 'FINANCE', m.id, 'NONE', NOW()
  FROM menu_screen m WHERE m.code = 'ORDER_PROGRESS';
