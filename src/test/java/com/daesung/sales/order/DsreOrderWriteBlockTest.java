package com.daesung.sales.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.daesung.sales.common.audit.CurrentAuditor;
import com.daesung.sales.common.exception.BusinessException;
import com.daesung.sales.dsre.gateway.DsreGateway;
import com.daesung.sales.order.config.OrderWriteProperties;
import com.daesung.sales.order.dto.OrderCreateRequest;
import com.daesung.sales.order.service.OrderService;
import com.daesung.sales.audit.service.StatusHistoryService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * DSRE 사본에 <b>직접 쓰는</b> 주문 등록·삭제를 막는다(발주처 2026-12-01 2번).
 *
 * <p>‼️<b>왜 막나.</b> [주문 조회/등록]의 <b>[+ 신규 주문 등록]</b>은 <b>DSRE 사본</b>에 쓰는데,
 * 바로 위 <b>주문 조회는 우리 매출 DB를 읽는다</b> — 같은 메뉴 안에서 쓰는 곳과 읽는 곳이 다르다.
 * 그래서 넣은 주문이 <b>그 화면에도 안 보이고</b>, 물류 작업요청서에도 올라오지 않으며,
 * <b>다음 사본 갱신 때 사라진다.</b> 2027 주문부터는 [매출 등록]으로 넣는다.
 *
 * <p>★통합테스트가 아니라 단위테스트인 이유: 그 컨트롤러는 {@code daesung.dsre.enabled=true}
 * 일 때만 뜬다(테스트 환경은 DSRE off). 경로가 아예 없어 405 가 난다.
 */
@DisplayName("DSRE 사본 쓰기 차단 — 주문 등록·삭제(발주처 2026-12-01)")
class DsreOrderWriteBlockTest {

    private OrderService service(boolean allow) {
        DsreGateway gw = mock(DsreGateway.class);
        CurrentAuditor auditor = mock(CurrentAuditor.class);
        when(auditor.username()).thenReturn("tester");
        when(gw.createOrder(any(), anyString())).thenReturn(777);
        return new OrderService(gw, new OrderWriteProperties(allow),
                mock(StatusHistoryService.class), auditor,
                mock(com.daesung.sales.sale.repository.SaleRepository.class),
                mock(com.daesung.sales.product.repository.ProductRepository.class),
                mock(com.daesung.sales.sale.service.SaleService.class),
                mock(com.daesung.sales.logistics.service.ShipmentService.class));
    }

    /** 기존 단위테스트(`OrderCreateValidationTest`)와 **같은 모양**으로 만든다. */
    private OrderCreateRequest req() {
        return new OrderCreateRequest(78331, "70501", "10001", null, null, null,
                "김선생", "010-0000-0000", null, null, null, null, null, null,
                List.of(new OrderCreateRequest.ClassLine("1반", null, 1, 0, 0, null)));
    }

    @Test
    @DisplayName("★★기본값은 **막음** — 열려 있으면 발주처가 같은 실수를 또 한다")
    void 기본은_막힌다() {
        assertThatThrownBy(() -> service(false).create(req()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("[매출 등록]");
    }

    @Test
    @DisplayName("★주문 삭제도 **막힌다** — 삭제도 사본을 건드린다(PM 2026-12-01)")
    void 삭제도_막힌다() {
        assertThatThrownBy(() -> service(false).delete(123, "시험"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("[매출 등록]");
    }

    @Test
    @DisplayName("‼️**설정으로 다시 열 수 있다** — 운영 DSRE 직접 연결 때 쓴다")
    void 설정으로_열린다() {
        assertThat(service(true).create(req())).isNotNull();
    }

    @Test
    @DisplayName("★막혔을 때 **사본을 건드리지 않는다** — 가드가 호출 전에 선다")
    void 막히면_사본에_안간다() {
        DsreGateway gw = mock(DsreGateway.class);
        CurrentAuditor auditor = mock(CurrentAuditor.class);
        when(auditor.username()).thenReturn("tester");
        OrderService s = new OrderService(gw, new OrderWriteProperties(false),
                mock(StatusHistoryService.class), auditor,
                mock(com.daesung.sales.sale.repository.SaleRepository.class),
                mock(com.daesung.sales.product.repository.ProductRepository.class),
                mock(com.daesung.sales.sale.service.SaleService.class),
                mock(com.daesung.sales.logistics.service.ShipmentService.class));

        assertThatThrownBy(() -> s.create(req())).isInstanceOf(BusinessException.class);
        verify(gw, never()).createOrder(any(), anyString());
    }
}
