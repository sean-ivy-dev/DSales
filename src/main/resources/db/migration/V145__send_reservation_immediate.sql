-- 바로 보내기도 서버를 거친다(PM 확정 2026-12-09 (가)안).
--
-- ★왜 — 12/22 새 설치본에는 발송 계정 정보가 없다(12/7 정본 ■6, 12/23 옛 키 끄기).
--   지금 바로 보내기는 **설치본 안의 계정 정보로 PC 가 직접** 보내므로,
--   키를 빼면 **바로 보내기가 통째로 멈춘다.** → 서버를 거치게 한다.
--
-- ★새로 만들 것이 많지 않다 — **바로 보내기 = 「지금 시각 예약」** 으로 처리하고,
--   등록 즉시 집어 보내 1분을 기다리지 않게 한다.
ALTER TABLE send_reservation
    ADD COLUMN immediate BOOLEAN NOT NULL DEFAULT FALSE
        COMMENT '바로 보내기로 들어온 건(예약 목록에서 구분해 보여 준다)',
    -- ‼️**중복 등록을 막는 열쇠다.**
    --   서버에 들어갔는데 응답이 끊기면 담당자는 보냈는지 모른다 → 다시 누른다 →
    --   **같은 메일이 두 번 나간다.** 화면이 만든 열쇠를 함께 보내면,
    --   같은 열쇠로 또 와도 서버가 **이미 받은 건을 돌려준다.**
    ADD COLUMN request_key VARCHAR(64) NULL
        COMMENT '화면이 만든 요청 열쇠(같은 열쇠는 한 번만 등록된다)';

-- NULL 은 여럿 허용되므로 열쇠를 안 보내는 쪽(배치·시험)은 영향이 없다.
CREATE UNIQUE INDEX uq_send_rsv_request_key ON send_reservation (request_key);
