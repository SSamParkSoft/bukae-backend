package com.java.bukae.config;

import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.java.bukae.external.gemini.dto.GeminiResponse; // Added import
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

/**
 * <h2>Resilience4j 통합 테스트 (Mock-Only)</h2>
 * <p>
 * 실제 외부 API 연동 없이 MockBean을 사용하여 서킷 브레이커 동작을 검증합니다.
 * 환경 변수 없이 안전하게 실행 가능합니다.
 * </p>
 */
@ActiveProfiles("test")
@SpringBootTest
public class ResilienceIntegrationTest {

    @Autowired
    private GeminiProcessor geminiProcessor; // AOP가 적용된 실제 빈 (내부에서 RestTemplate만 Mocking됨을 기대하거나, 아래처럼 통째로 Mocking)

    // 주의: GeminiProcessor 자체에 @CircuitBreaker가 붙어있으므로,
    // Spring AOP 프록시가 동작하려면 @MockBean을 'GeminiProcessor'가 아닌 'RestTemplate'에 걸거나,
    // 혹은 AOP 동작 확인을 위해 SpyBean을 써야 할 수도 있습니다.
    // 하지만 여기서는 "GeminiProcessor의 메소드 호출 시" 서킷이 열리는지 확인해야 하므로,
    // GeminiProcessor 로직 내부에서 예외가 발생하도록 유도해야 합니다.
    //
    // 가장 확실한 방법:
    // 실제 Bean을 띄우되, 내부의 'geminiRestTemplate'을 Mocking하여 예외를 던지게 함.
    // 하지만 GeminiProcessor가 @Component로 등록되어 있고 생성자 주입을 받으므로,
    // @MockBean으로 의존성인 RestTemplate을 교체합니다.

    @MockitoBean(name = "geminiRestTemplate")
    private org.springframework.web.client.RestTemplate restTemplate;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Test
    @DisplayName("외부 API 연속 실패 시 서킷 브레이커가 OPEN 상태로 전환된다")
    void circuitBreakerOpensOnFailures() {
        // Given
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("gemini");
        circuitBreaker.transitionToClosedState(); // 초기화

        // Mock: 무조건 예외 발생시킴
        // Type Safety: 구체적인 Class 타입을 지정하여 제네릭 경고 해결 (GeminiProcessor 실사용 코드와 일치시킴)
        doThrow(new RuntimeException("Simulated External API Error"))
                .when(restTemplate).exchange(anyString(), any(), any(), eq(GeminiResponse.class));

        // When
        // 설정상: min calls=5, fail rate=50%
        // 10번 호출 시도 (모두 실패)
        IntStream.range(0, 10).forEach(i -> {
            try {
                geminiProcessor.sendRequest(GeminiRequest.builder().build(), "key", "url", "test");
            } catch (Exception ignored) {
                // 예외 무시
            }
        });

        // Then
        // 서킷 브레이커 상태 확인: OPEN
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // OPEN 상태에서의 추가 호출 시 차단 예외 발생 확인
        Throwable thrown = catchThrowable(
                () -> geminiProcessor.sendRequest(GeminiRequest.builder().build(), "key", "url", "test"));

        assertThat(thrown).isInstanceOf(CallNotPermittedException.class);
    }
}
