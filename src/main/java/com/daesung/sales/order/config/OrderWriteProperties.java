package com.daesung.sales.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * DSRE 사본에 <b>직접 쓰는</b> 주문 경로를 열고 닫는다(발주처 2026-12-01 2번).
 *
 * <p>‼️<b>왜 막나.</b> [주문 조회/등록]의 <b>[+ 신규 주문 등록]</b>과 <b>주문 삭제</b>는
 * <b>DSRE 사본</b>에 기록된다. 그런데 바로 위 <b>주문 조회는 우리 매출 DB를 읽는다</b> —
 * 같은 메뉴 안에서 쓰는 곳과 읽는 곳이 달라, 넣은 주문이 **그 화면에도 안 보이고**
 * 물류 작업요청서에도 올라오지 않으며 <b>다음 사본 갱신 때 사라진다.</b>
 * 2027 주문부터는 <b>[매출 등록]</b>으로 넣는다(발주처 확정).
 *
 * <p>★<b>설정으로 둔다</b>(PM 2026-12-01) — 운영 DSRE에 직접 연결하면 다시 열어야 한다.
 * <b>기본값은 막음</b>이다. 지금 열어 두면 같은 실수가 또 나온다.
 *
 * <p>★<b>조회와 상태 변경은 막지 않는다</b> — 그쪽은 DSRE 상태를 읽고 바꾸는 정당한 일이다.
 * 권한으로 막을 수 없는 것도 같은 이유다: 그 셋이 모두 {@code /orders/**} 한 칸에 있어
 * 권한을 내리면 조회까지 함께 닫힌다.
 *
 * @param dsreWriteEnabled DSRE 사본에 쓰는 주문 등록·삭제를 허용할지. 기본 {@code false}.
 */
@ConfigurationProperties(prefix = "daesung.order")
public record OrderWriteProperties(Boolean dsreWriteEnabled) {

    public boolean allowDsreWrite() {
        return Boolean.TRUE.equals(dsreWriteEnabled);
    }
}
