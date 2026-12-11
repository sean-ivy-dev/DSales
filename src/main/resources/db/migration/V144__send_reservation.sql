-- 예약발송 — 이메일 · 문자를 미리 걸어 두고 **서버가 때 맞춰 보낸다**.
-- 근거: 연구소 요구(DSRE 수정요청안 7/10본) — "PC 가 꺼져 있어도 발송".
--
-- ★왜 매출 DB 인가 — DSRE DB 에 둘 수 없다.
--   매출 서버 → 운영 DSRE DB(3306) 방향이 대성 방화벽에 막혀 있어 읽을 수 없고,
--   같은 서버 안의 DSRE 사본은 갱신 때 통째로 지워졌다 다시 만들어져 **예약 건이 사라진다**.
--   → 예약은 매출 DB 에 두고, DSRE2 가 **매출 서버 API 로** 등록한다
--     (PC 에서 나가는 방향이라 방화벽을 건드리지 않는다).
--
-- ★발송 수단은 이미 있는 것을 그대로 쓴다 — 이메일 AWS SES(SMTP) · 문자 알리고.
--   새로 만드는 것은 「PC 가 꺼져 있어도」 하나뿐이다.
--
-- ‼️**서버가 둘이다**(운영·시험). 같은 배포가 양쪽에 올라가므로 한 예약을 둘이 집어
--   **두 번 보내는 사고**가 날 수 있다 → `status` 조건부 UPDATE 로 먼저 집은 쪽만 가져간다
--   (재고 잔량과 같은 방식. read-modify-write 를 쓰지 않는다).

CREATE TABLE send_reservation (
    id              BIGINT       NOT NULL AUTO_INCREMENT,

    channel         VARCHAR(10)  NOT NULL    COMMENT '발송 수단: EMAIL(SES) / SMS(알리고)',
    title           VARCHAR(200) NULL        COMMENT '제목. 문자는 넣으면 LMS·MMS 로 나간다',
    body            TEXT         NOT NULL    COMMENT '내용. ‼️문자는 1000자(2000byte) 상한 — 서버가 검사한다',

    sender          VARCHAR(100) NOT NULL    COMMENT '보내는 사람. 이메일=주소, 문자=발신번호',
    sender_name     VARCHAR(100) NULL        COMMENT '보내는 사람 표시 이름(이메일만)',

    scheduled_at    DATETIME     NOT NULL    COMMENT '보낼 시각. 이 시각이 지나면 집어 간다',

    -- ★상태는 이 표의 심장이다. 조건부 UPDATE 의 대상이라 인덱스를 함께 건다.
    status          VARCHAR(12)  NOT NULL DEFAULT 'PENDING'
                    COMMENT 'PENDING(대기) / SENDING(발송중) / DONE(완료) / FAILED(실패) / CANCELED(취소)',

    -- ‼️두 서버가 같은 건을 집지 않게 — 집은 쪽이 자기를 적는다. 비정상 종료 복구에도 쓴다.
    claimed_by      VARCHAR(60)  NULL        COMMENT '이 건을 집어 간 서버(호스트명)',
    claimed_at      DATETIME     NULL        COMMENT '집어 간 시각. 오래 SENDING 이면 되돌린다',

    started_at      DATETIME     NULL        COMMENT '발송 시작 시각',
    finished_at     DATETIME     NULL        COMMENT '발송 끝난 시각',

    total_count     INT          NOT NULL DEFAULT 0  COMMENT '수신처 수',
    sent_count      INT          NOT NULL DEFAULT 0  COMMENT '보낸 수',
    fail_count      INT          NOT NULL DEFAULT 0  COMMENT '못 보낸 수',
    blocked_count   INT          NOT NULL DEFAULT 0  COMMENT '‼️시험 서버에서 막힌 수(허용 수신처 밖)',

    fail_reason     VARCHAR(500) NULL        COMMENT '건 전체가 실패한 사유(준비 단계 오류 등)',

    -- ★누가 걸었는지. (다) 인증이라 **서버가 검증한 신원**이다 — 화면이 적어 보낸 값이 아니다.
    created_by      VARCHAR(50)  NOT NULL    COMMENT '예약을 건 계정',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by      VARCHAR(50)  NULL        COMMENT '마지막으로 고친 계정',
    updated_at      DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    canceled_by     VARCHAR(50)  NULL,
    canceled_at     DATETIME     NULL,

    PRIMARY KEY (id)
) COMMENT '예약발송 — 건' CHARSET = utf8mb4;

-- 발송기가 1분마다 보는 조건이다. 이 인덱스가 없으면 표가 쌓일수록 느려진다.
CREATE INDEX ix_send_rsv_pick   ON send_reservation (status, scheduled_at);
-- 예약 목록 화면(구분 · 기간)
CREATE INDEX ix_send_rsv_list   ON send_reservation (channel, scheduled_at);
CREATE INDEX ix_send_rsv_author ON send_reservation (created_by, scheduled_at);


CREATE TABLE send_reservation_target (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    reservation_id  BIGINT       NOT NULL,

    recipient       VARCHAR(200) NOT NULL    COMMENT '받는 곳. 이메일=주소, 문자=번호(숫자만 저장)',
    display_name    VARCHAR(200) NULL        COMMENT '학교·학원·거래처명 등 화면에 보일 이름',

    status          VARCHAR(12)  NOT NULL DEFAULT 'PENDING'
                    COMMENT 'PENDING / SENT / FAILED / BLOCKED(시험 서버 차단) / SKIPPED(형식 오류·중복)',
    fail_reason     VARCHAR(300) NULL        COMMENT '‼️어느 수신처가 왜 안 갔는지. 조용히 삼키지 않는다',
    sent_at         DATETIME     NULL,

    PRIMARY KEY (id),
    CONSTRAINT fk_send_rsv_target FOREIGN KEY (reservation_id)
        REFERENCES send_reservation (id) ON DELETE CASCADE
) COMMENT '예약발송 — 수신처' CHARSET = utf8mb4;

CREATE INDEX ix_send_rsv_target ON send_reservation_target (reservation_id, status);


-- ‼️**첨부는 DB 에 담는다. 서버 폴더에 두면 안 된다.**
--   배포가 도커라 **재배포 때 로컬 파일이 사라진다.** 예약발송은 미래 시각에 보내는 기능이라,
--   12/22 배포 같은 재시작 한 번에 그 전에 올린 첨부가 날아가고 **첨부 없는 메일이 나간다.**
--   (거래처 문서 보관함도 같은 이유로 DB LONGBLOB 을 쓴다 — 외부 스토리지 설정이 아직 없다)
--   ★S3 가 생기면 이 칸을 경로로 바꾸고 서비스 한 곳만 고치면 된다.
CREATE TABLE send_reservation_file (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    reservation_id  BIGINT       NOT NULL,

    file_name       VARCHAR(255) NOT NULL    COMMENT '원래 파일명(받는 사람이 보는 이름)',
    content         LONGBLOB     NOT NULL    COMMENT '파일 내용. 보낸 뒤 일정 기간 지나면 비운다',
    size_bytes      BIGINT       NOT NULL DEFAULT 0,
    content_type    VARCHAR(120) NULL,
    purged_at       DATETIME     NULL        COMMENT '내용을 비운 시각(보관 기간이 지나 정리됨)',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (id),
    CONSTRAINT fk_send_rsv_file FOREIGN KEY (reservation_id)
        REFERENCES send_reservation (id) ON DELETE CASCADE
) COMMENT '예약발송 — 첨부. ‼️문자는 이미지 1개만 나간다(알리고 제약)' CHARSET = utf8mb4;

CREATE INDEX ix_send_rsv_file ON send_reservation_file (reservation_id);
