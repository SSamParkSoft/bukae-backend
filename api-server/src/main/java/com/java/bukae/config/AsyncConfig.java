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
 * 비동기 작업(Async) 처리를 위한 스레드 풀 설정 클래스.
 * <p>
 * <b>주요 역할:</b>
 * <ul>
 * <li>외부 API 호출(Gemini 등)과 같이 시간이 오래 걸리는 I/O 작업을 별도 스레드에서 처리하여
 * 메인 서블릿 스레드(Tomcat)의 병목을 방지합니다.</li>
 * <li>메인 스레드의 로그 추적 정보(TraceId 등)를 비동기 스레드로 전파하여
 * 전체 요청 흐름을 끊기지 않고 추적할 수 있게 합니다.</li>
 * </ul>
 * </p>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * 외부 API 연동 전용 Executor 빈 등록.
     * <p>
     * <b>설정 가이드:</b>
     * <ul>
     * <li><b>CorePoolSize(10):</b> 평상시 대기하는 스레드 수. I/O 작업이 많으므로 CPU 코어 수보다 넉넉하게 설정합니다.</li>
     * <li><b>MaxPoolSize(50):</b> 트래픽 폭주 시 확장 가능한 최대 스레드 수입니다.</li>
     * <li><b>QueueCapacity(100):</b> 모든 스레드가 바쁠 때 작업을 대기시킬 큐의 크기입니다.</li>
     * <li><b>CallerRunsPolicy:</b> 큐까지 가득 찼을 때, 요청을 거부(Exception)하는 대신
     * 요청한 스레드(Main)에서 직접 실행하게 하여 데이터 유실을 방지하고 자연스러운 속도 조절(Backpressure)을 유도합니다.</li>
     * <li><b>Graceful Shutdown:</b> 애플리케이션 종료 시 진행 중인 작업이 완료될 때까지 최대 60초간 대기합니다.</li>
     * </ul>
     * </p>
     *
     * @return Executor 객체
     */
    @Bean(name = "apiExecutor")
    public Executor apiExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

        executor.setCorePoolSize(10);
        executor.setMaxPoolSize(50);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("Gemini-Async-");

        // [중요] MDC 정보(TraceId)를 비동기 스레드로 넘겨주는 데코레이터 설정
        executor.setTaskDecorator(new MdcTaskDecorator());

        // [안전 장치] 리소스 고갈 시 에러 대신 메인 스레드에서 처리 (속도 저하를 감수하고 안정성 확보)
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());

        // [운영 안전성] 서버 종료 시 진행 중인 작업 마무리 보장
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);

        executor.initialize();
        return executor;
    }

    /**
     * 비동기 스레드 실행 전후에 MDC(Mapped Diagnostic Context) 정보를 복사/초기화하는 데코레이터.
     * <p>
     * 이 설정이 없으면 비동기 메서드(@Async) 내에서 로그를 찍을 때 TraceId가 사라져서,
     * 에러 발생 시 어떤 요청에서 시작된 것인지 추적할 수 없게 됩니다.
     * </p>
     */
    public static class MdcTaskDecorator implements TaskDecorator {

        @Override
        @NonNull // Spring Framework의 Null Safety 준수 (경고 제거)
        public Runnable decorate(@NonNull Runnable runnable) {
            // 1. 현재 스레드(Caller)의 Context 맵을 캡처
            Map<String, String> contextMap = MDC.getCopyOfContextMap();

            return () -> {
                try {
                    // 2. 비동기 스레드(Callee)에 Context 설정
                    if (contextMap != null) {
                        MDC.setContextMap(contextMap);
                    }
                    // 3. 실제 비동기 로직 실행
                    runnable.run();
                } finally {
                    // 4. 스레드 풀 반환 시 Context 정리 (필수: 스레드 재사용 시 오염 방지)
                    MDC.clear();
                }
            };
        }
    }
}