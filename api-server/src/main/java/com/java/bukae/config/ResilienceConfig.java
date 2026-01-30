package com.java.bukae.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.EntryRemovedEvent;
import io.github.resilience4j.core.registry.EntryReplacedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import jakarta.persistence.OptimisticLockException;
import org.hibernate.StaleObjectStateException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.web.client.ResourceAccessException;
import java.io.IOException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/**
 * <h2>Resilience4j 설정</h2>
 * <p>
 * 서킷 브레이커(Circuit Breaker) 및 재시도(Retry) 정책을 정의합니다.
 * 외부 API 연동 시 장애 전파를 차단하고, 일시적 오류에 대한 복원력을 확보합니다.
 * </p>
 */
@Slf4j
@Configuration
public class ResilienceConfig {

        private static final int SLIDING_WINDOW_SIZE = 10;
        private static final int MINIMUM_NUMBER_OF_CALLS = 5;
        private static final float FAILURE_RATE_THRESHOLD = 50.0f; // 50% 실패 시 Open
        private static final int WAIT_DURATION_IN_OPEN_STATE_SECONDS = 10;
        private static final int PERMITTED_NUMBER_OF_CALLS_IN_HALF_OPEN_STATE = 3;

        /**
         * 기본 서킷 브레이커 레지스트리 설정.
         * 모든 서킷 브레이커 인스턴스에 공통 적용될 기본 설정을 정의합니다.
         */
        @Bean
        public CircuitBreakerRegistry circuitBreakerRegistry() {
                CircuitBreakerConfig defaultConfig = CircuitBreakerConfig.custom()
                                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                                .slidingWindowSize(SLIDING_WINDOW_SIZE)
                                .minimumNumberOfCalls(MINIMUM_NUMBER_OF_CALLS)
                                .failureRateThreshold(FAILURE_RATE_THRESHOLD)
                                .waitDurationInOpenState(Duration.ofSeconds(WAIT_DURATION_IN_OPEN_STATE_SECONDS))
                                .permittedNumberOfCallsInHalfOpenState(PERMITTED_NUMBER_OF_CALLS_IN_HALF_OPEN_STATE)
                                .automaticTransitionFromOpenToHalfOpenEnabled(true) // 자동 복구 시도
                                .build();

                return CircuitBreakerRegistry.of(defaultConfig);
        }

        /**
         * 재시도(Retry) 레지스트리 설정.
         * - default: 외부 API 통신용 (IOException 등)
         * - creditTransaction: DB 낙관적 락 충돌용 (OptimisticLockingFailureException)
         */
        @Bean
        public RetryRegistry retryRegistry() {
                // 1. 기본 설정 (External API)
                RetryConfig defaultConfig = RetryConfig.custom()
                                .maxAttempts(3) // 최대 3회 재시도
                                .waitDuration(Duration.ofMillis(500)) // 0.5초 대기
                                .retryExceptions(ResourceAccessException.class, IOException.class) // 네트워크 오류 시 재시도
                                .build();

                // 2. 크레딧 트랜잭션 전용 설정 (DB Concurrency)
                // - 낙관적 락 충돌 및 일시적 DB 락 획득 실패 시 재시도
                RetryConfig creditConfig = RetryConfig.custom()
                                .maxAttempts(3)
                                .waitDuration(Duration.ofMillis(100)) // 빠른 회복
                                .retryExceptions(
                                                ObjectOptimisticLockingFailureException.class, // Spring Data Optimistic
                                                                                               // Lock
                                                OptimisticLockException.class, // JPA Standard Optimistic Lock (Jakarta)
                                                StaleObjectStateException.class, // Hibernate Optimistic Lock
                                                PessimisticLockingFailureException.class // DB Deadlock / Lock Timeout
                                                                                         // (Covers
                                                                                         // CannotAcquireLockException)
                                )
                                .build();

                RetryRegistry registry = RetryRegistry.of(defaultConfig);
                registry.addConfiguration("creditTransaction", creditConfig);

                return registry;
        }

        /**
         * 서킷 브레이커 상태 변경 로그 리스너.
         * 상태 변경(CLOSED <-> OPEN) 시 로그를 남겨 모니터링을 돕습니다.
         */
        @Bean
        public RegistryEventConsumer<CircuitBreaker> circuitBreakerEventConsumer() {
                return new RegistryEventConsumer<>() {
                        @Override
                        public void onEntryAddedEvent(
                                        EntryAddedEvent<CircuitBreaker> entryAddedEvent) {
                                entryAddedEvent.getAddedEntry().getEventPublisher()
                                                .onStateTransition(event -> log.warn(
                                                                "⚡ [CircuitBreaker] 상태 변경: {} ({} -> {})",
                                                                event.getCircuitBreakerName(),
                                                                event.getStateTransition().getFromState(),
                                                                event.getStateTransition().getToState()));
                        }

                        @Override
                        public void onEntryRemovedEvent(
                                        EntryRemovedEvent<CircuitBreaker> entryRemovedEvent) {
                        }

                        @Override
                        public void onEntryReplacedEvent(
                                        EntryReplacedEvent<CircuitBreaker> entryReplacedEvent) {
                        }
                };
        }
}
