package com.daesung.sales.config;

import java.util.concurrent.Executor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 바로 보내기를 <b>화면을 멈추지 않고</b> 처리할 스레드.
 *
 * <p>‼️<b>스레드를 1개만 둔다.</b> 여럿이면 같은 시각에 여러 건이 나가 <b>초당 제한을 넘긴다</b>
 * (속도 조절은 한 줄씩 차례로 보내는 것을 전제로 한다). 여러 담당자가 동시에 눌러도
 * 서버가 차례로 보내고, 기다리는 건은 화면에 「대기」로 보인다.
 *
 * <p>★대기 줄이 꽉 차면 <b>부른 쪽이 직접 처리</b>한다(버리지 않는다) —
 * 바로 보내기는 담당자가 결과를 기다리는 작업이라, 조용히 사라지면 보냈다고 믿는다.
 */
@Configuration
@EnableAsync
@ConditionalOnProperty(name = "daesung.send-reservation.enabled", havingValue = "true")
public class SendReservationAsyncConfig {

    @Bean("sendReservationExecutor")
    public Executor sendReservationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("send-rsv-");
        executor.setRejectedExecutionHandler(
                new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
