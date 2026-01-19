package com.java.bukae.config;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.lang.NonNull;
import org.springframework.scheduling.annotation.EnableAsync;
import java.util.Map;
import java.util.concurrent.Executor;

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
    /**
     * 외부 API(Gemini, 쇼핑몰 API) 연동 전용 실행기 (가상 스레드 기반)
     * <p>
     * <b>설계 원칙 (Java 21 Virtual Threads):</b>
     * <ul>
     * <li><b>No Pooling:</b> 가상 스레드는 생성 비용이 매우 저렴하므로 풀링하지 않고 요청마다 생성합니다.</li>
     * <li><b>Throughput:</b> I/O Blocking 시 캐리어 스레드를 점유하지 않아 수천 개의 동시 요청 처리가
     * 가능합니다.</li>
     * <li><b>Simple:</b> 복잡한 Core/Max/Queue 튜닝이 제거되어 유지보수가 용이합니다.</li>
     * </ul>
     */
    @Bean(name = "apiExecutor")
    public Executor apiExecutor() {
        // ✔ Spring Boot 3.5+ (Spring Framework 6.1+)
        // SimpleAsyncTaskExecutor에 가상 스레드 활성화 옵션 사용
        org.springframework.core.task.SimpleAsyncTaskExecutor executor = new org.springframework.core.task.SimpleAsyncTaskExecutor(
                "ApiAsync-");

        // [핵심] 가상 스레드 사용 설정 (true)
        executor.setVirtualThreads(true);

        // [핵심] 분산 추적을 위한 로그 컨텍스트 전파 (MDC)
        // 가상 스레드도 ThreadLocal을 지원하므로 동일하게 동작함
        executor.setTaskDecorator(new MdcTaskDecorator());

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