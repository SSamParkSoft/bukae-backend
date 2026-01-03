package com.java.bukae.config;

import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestTemplate;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;

/**
 * <h2> Resilience 통합 테스트 (Mock-Only Integration)</h2>
 * <p>
 * 서킷 브레이커(CircuitBreaker) 설정이 올바르게 적용되어 있는지 검증합니다.<br>
 * 실제 외부 API 호출 없이 {@link RestTemplate}을 Mocking 하여 장애 상황을 시뮬레이션합니다.
 * </p>
 */
@ActiveProfiles("test")
@SpringBootTest
public class ResilienceIntegrationTest {

    @Autowired
    private GeminiProcessor geminiProcessor;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoBean(name = "geminiRestTemplate")
    private RestTemplate restTemplate;

    @Test
    @DisplayName("circuitBreakerOpensOnFailures: 외부 API 연속 실패 시 서킷 브레이커가 OPEN 상태로 전환되고 추가 요청을 차단한다")
    void circuitBreakerOpensOnFailures() {
        // Given
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("gemini");
        circuitBreaker.transitionToClosedState(); // 상태 초기화 (CLOSED)

        String targetUrl = "https://api.gemini.com/v1/generate";
        String apiKey = "dummy-api-key";
        GeminiRequest requestBody = GeminiRequest.builder().build();

        // Mock: 모든 RestTemplate 요청에 대해 예외 발생 (장애 시뮬레이션)
        doThrow(new RuntimeException("Simulated External API Error"))
                .when(restTemplate)
                .exchange(anyString(), any(HttpMethod.class), any(HttpEntity.class), eq(GeminiResponse.class));

        // When
        // 서킷 브레이커 설정: slidingWindowSize=10, failureRateThreshold=50% 가정
        // (application.yml 설정에 따름)
        // 충분한 횟수(10회)만큼 실패 요청을 발생시킴
        IntStream.range(0, 10).forEach(i -> {
            try {
                geminiProcessor.sendRequest(requestBody, apiKey, targetUrl, "test-prompt");
            } catch (Exception ignored) {
                // 서킷 브레이커가 감지하도록 예외를 발생시키되, 테스트 루프는 계속 진행
            }
        });

        // Then
        // 1. 서킷 브레이커 상태가 OPEN 으로 변경되었는지 검증
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // 2. OPEN 상태에서 추가 요청 시 CallNotPermittedException 발생 검증 (Fail Fast)
        Throwable thrown = catchThrowable(
                () -> geminiProcessor.sendRequest(requestBody, apiKey, targetUrl, "test-prompt"));

        assertThat(thrown).isInstanceOf(CallNotPermittedException.class);
    }
}
