-- 9번 ① 자재 분류 칸 (발주처 2026-12-02 「그대로」 확정)
--
-- 자재에 칸이 여섯(코드·이름·자재구분·사용여부·비고)뿐이고 **분류 칸이 없었다**.
-- 선택지는 **도서 분류를 그대로** 쓴다(products.cat_code/cat_name) + 맨 위에 「공통」.
-- 근거: 11/30 에 드린 선택지 목록 666개가 도서 분류 그대로였고 발주처가 그대로 확정.
--
-- ‼️기존 자재 54종은 **빈 칸으로 둔다** — 자동으로 채우지 않는다(발주처 확정).
--   담당자가 화면에서 하나씩 고른다.
-- ‼️NULL 을 허용한다 — 분류를 고르지 않은 자재가 정상 상태다.
ALTER TABLE materials
    ADD COLUMN cat_code VARCHAR(20) NULL COMMENT '분류코드. 도서 분류 그대로. 공통 자재는 COMMON',
    ADD COLUMN cat_name VARCHAR(100) NULL COMMENT '분류명(찍어 둔 값). 분류표가 바뀌어도 당시 이름이 남는다';

-- 분류로 거르는 조회가 들어오므로 인덱스를 둔다(자재는 적지만 BOM 조인에서 함께 쓰인다).
CREATE INDEX ix_materials_cat ON materials (cat_code);
