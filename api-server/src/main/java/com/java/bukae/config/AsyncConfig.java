package com.java.bukae.config;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.lang.NonNull;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * [비동기 작업 실행기 설정 (Async Infrastructure)]
 * <p>
 * 서비스의 응답 속도 향상을 위해 I/O 집약적 작업(Gemini API 등)을 별도 스레드 풀에서 처리합니다.
 * t3.small(2vCPU, 2GB RAM) 자원 제약 환경에 최적화된 스레드 모델을 정의합니다.
 * </p>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * 외부 API(Gemini, 쇼핑몰 API) 연동 전용 스레드 풀
     * <p>
     * <b>수치 결정 근거 (t3.small 맞춤형):</b>
     * <ul>
     * <li><b>CorePoolSize(4):</b> t3.small의 2 vCPU 환경에서 컨텍스트 스위칭 부하를 최소화하면서 I/O 대기
     * 시간을 활용하기 위한 최소 수치.</li>
     * <li><b>MaxPoolSize(8):</b> 2GB 메모리 제약을 고려하여, 스레드 폭증으로 인한 OOM(Out Of Memory)을
     * 방지하기 위해 50에서 20으로 하향 조정.</li>
     * <li><b>QueueCapacity(30):</b> 메모리 점유를 줄이기 위해 큐 크기를 적절히 제한하되, 초과분은
     * CallerRunsPolicy로 처리.</li>
     * </ul>
     */
    @Bean(name = "apiExecutor")
    public Executor apiExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(30);
        executor.setThreadNamePrefix("ApiAsync-");

        // [핵심] 분산 추적을 위한 로그 컨텍스트 전파
        executor.setTaskDecorator(new MdcTaskDecorator());

        // [안전] 자원 고갈 시 호출 스레드에서 직접 실행하여 자연스러운 유입 속도 제한(Backpressure) 구현
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());

        // [운영] 배포 시 진행 중인 비동기 작업의 완료를 보장 (최대 60초)
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);

        executor.initialize();
        return executor;
    }

    /**
     * <h3>로그 컨텍스트(MDC) 전파 데코레이터</h3>
     * <p>
     * 메인 스레드의 TraceId 등 진단 정보를 비동기 스레드로 복사하여,
     * 비동기 구간에서도 동일한 로그 추적 ID를 유지할 수 있게 합니다.
     * </p>
     */
    public static class MdcTaskDecorator implements TaskDecorator {

        @Override
        @NonNull
        public Runnable decorate(@NonNull Runnable runnable) {
            // 현재(Main) 스레드의 로그 컨텍스트 스냅샷 캡처
            Map<String, String> contextMap = MDC.getCopyOfContextMap();

            return () -> {
                try {
                    // 비동기 스레드에 컨텍스트 주입
                    if (contextMap != null) {
                        MDC.setContextMap(contextMap);
                    }
                    runnable.run();
                } finally {
                    // 스레드 풀 반환 전 컨텍스트 정리 (ThreadLocal 오염 방지)
                    MDC.clear();
                }
            };
        }
    }
}