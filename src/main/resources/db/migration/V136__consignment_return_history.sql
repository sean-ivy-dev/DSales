-- 위탁 반품 이력 (발주처 2026-12-01)
--
-- ‼️지금까지 위탁 반품은 **미결 원장에 수량만 누적**됐다(`consignment_out.returned_qty`).
--   그래서 두 가지를 못 했다.
--     ① 출고/반품 조회에 「반품 줄」로 못 보인다 — **반품한 날짜가 어디에도 없다.**
--     ② 잘못 넣은 반품을 **되돌릴 수 없다** — 무엇을 얼마나 넣었는지 기록이 없다.
--   재고 이벤트는 2줄 남지만 **전표번호가 없어** 어느 미결의 반품인지 특정할 수 없었다.
--
-- → 반품 한 번을 **한 행**으로 남긴다. 전표번호 `CR-yyyyMMdd-n` 을 붙이고
--   같은 번호를 재고 이벤트에도 찍어, 그 번호 하나로 조회·되돌리기가 모두 된다.

CREATE TABLE consignment_return (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    return_no           VARCHAR(30)  NOT NULL COMMENT '반품 전표번호 CR-yyyyMMdd-n. 재고 이벤트에도 같은 번호가 찍힌다',
    consignment_out_id  BIGINT       NOT NULL COMMENT '어느 미결(consignment_out)의 반품인가',
    processed_date      DATE         NOT NULL COMMENT '반품 처리일 — 출고/반품 조회의 거래일자가 이 값이다',
    return_qty          INT          NOT NULL COMMENT '반품 수량(양수). Case1+Case2 합',
    case2_qty           INT          NOT NULL DEFAULT 0 COMMENT '미정산분 반품(위탁창고→물류창고 재고 이동)',
    case1_qty           INT          NOT NULL DEFAULT 0 COMMENT '확정매출분 반품(매출 반품 행을 만든다)',
    canceled            BOOLEAN      NOT NULL DEFAULT FALSE COMMENT '되돌렸는가. 되돌려도 행은 남는다(기록)',
    canceled_at         DATETIME     NULL,
    canceled_by         VARCHAR(50)  NULL,
    cancel_reason       VARCHAR(255) NULL,
    memo                VARCHAR(255) NULL,
    created_at          DATETIME     NOT NULL,
    created_by          VARCHAR(50)  NULL,
    updated_at          DATETIME     NULL,
    updated_by          VARCHAR(50)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_consign_return_no (return_no),
    KEY ix_consign_return_out (consignment_out_id),
    KEY ix_consign_return_date (processed_date),
    CONSTRAINT fk_consign_return_out FOREIGN KEY (consignment_out_id) REFERENCES consignment_out (id),
    -- 수량은 양수이고, Case1+Case2 가 합과 맞아야 한다. 어긋나면 넣지 못하게 막는다.
    CONSTRAINT ck_consign_return_qty  CHECK (return_qty > 0),
    CONSTRAINT ck_consign_return_split CHECK (case1_qty >= 0 AND case2_qty >= 0
                                              AND case1_qty + case2_qty = return_qty)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
  COMMENT='위탁 반품 이력 — 반품 한 번이 한 행. 되돌리기·조회 표시의 근거';

-- 반품 전표 채번 (CR-)
INSERT IGNORE INTO seq_registry (seq_name, seq_val) VALUES ('seq_consign_return_no', 0);
