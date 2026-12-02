-- 9번 ② 물류비 단가 수정 이력 (발주처 2026-12-02 「그대로」 확정)
--
-- ‼️왜 필요한가 — **바뀌기 전 값이 어디에도 안 남았다.**
--   물류비 단가는 DSRE2 `tbl_logis_cost` 에 **제자리 UPDATE** 되고 DSRE2 에는 이력 표가 없다.
--   우리 쪽 `logis_rate_override` 는 「담당자가 직접 고친 행」 표시일 뿐
--   무엇을 얼마에서 얼마로 바꿨는지는 담지 않는다.
--   → 「단가 2줄(시행코드 1006 · 3566)이 왜 달라졌나」를 되짚을 수가 없었다.
--
-- ★이력은 **우리 매출 DB** 에 남긴다 — DSRE2 는 사본 갱신으로 통째로 덮이므로
--   거기에 남기면 갱신과 함께 사라진다(그게 1006 · 3566 이 소리 없이 되돌아간 원인이다).
CREATE TABLE logis_rate_history (
    id              BIGINT       NOT NULL AUTO_INCREMENT,

    dtl_cd          INT          NULL        COMMENT 'DSRE 시행코드. 0=회수단가. 우리 상품 단가만 바뀐 경우 NULL',
    product_id      BIGINT       NULL        COMMENT '우리 상품 id(우리 단가 행이 바뀐 경우)',
    product_code    VARCHAR(50)  NULL        COMMENT '상품코드(찍어 둔 값 — 상품이 지워져도 남는다)',
    product_name    VARCHAR(200) NULL        COMMENT '상품명(찍어 둔 값)',

    field_code      VARCHAR(20)  NOT NULL    COMMENT '바뀐 칸: paper/omr/etc/label/basic/trade/bSpare/packType',
    field_name      VARCHAR(40)  NOT NULL    COMMENT '바뀐 칸의 한글 이름(시험지단가 등)',
    old_value       VARCHAR(40)  NULL        COMMENT '이전 값. 숫자도 문자로 담는다(bSpare 가 Y/N)',
    new_value       VARCHAR(40)  NULL        COMMENT '바뀐 값',

    source          VARCHAR(20)  NOT NULL    COMMENT 'MANUAL(개별)/BULK(일괄)/WORK_TYPE(작업구분반영)/RETURN_RATE(회수)/REPLICA_REFRESH(사본갱신)',
    batch_no        VARCHAR(40)  NULL        COMMENT '일괄 묶음 번호. 한 번에 수백 줄이 생겨 화면에서 접어 보이려면 필요하다',
    reason          VARCHAR(300) NULL        COMMENT '사유(선택 — 발주처 확정)',

    changed_at      DATETIME(6)  NOT NULL,
    changed_by      VARCHAR(60)  NULL,

    PRIMARY KEY (id),
    -- 시행코드 한 줄의 이력을 시간 역순으로 보는 것이 기본 조회다.
    KEY ix_lrh_dtl (dtl_cd, changed_at),
    KEY ix_lrh_product (product_id, changed_at),
    -- 기간으로 훑는 목록 + 일괄 묶음 접기.
    KEY ix_lrh_at (changed_at),
    KEY ix_lrh_batch (batch_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '물류비 단가 수정 이력(9번 ②)';

-- 사본 갱신 전 단가를 찍어 두는 표. 갱신 뒤 다시 읽어 **달라진 줄만** 이력에 남긴다.
--
-- ‼️사본 갱신은 **우리 앱을 거치지 않는다**(운영 덤프를 통째로 부어 넣는다) —
--   그래서 그 순간 아무 기록도 남지 않았다. 갱신 절차에서 두 번 부르는 것으로 메운다.
CREATE TABLE logis_rate_snapshot (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    taken_at    DATETIME(6) NOT NULL        COMMENT '찍은 시각. 같은 시각이 한 묶음이다',
    taken_by    VARCHAR(60) NULL,
    dtl_cd      INT         NOT NULL,
    paper       INT         NOT NULL,
    omr         INT         NOT NULL,
    etc         INT         NOT NULL,
    label       INT         NOT NULL,
    basic       INT         NOT NULL,
    trade       INT         NOT NULL,
    packtype    INT         NOT NULL,
    b_spare     VARCHAR(1)  NULL,
    PRIMARY KEY (id),
    KEY ix_lrs_taken (taken_at),
    KEY ix_lrs_dtl (taken_at, dtl_cd)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '사본 갱신 전·후 비교용 단가 스냅샷(9번 ②)';
