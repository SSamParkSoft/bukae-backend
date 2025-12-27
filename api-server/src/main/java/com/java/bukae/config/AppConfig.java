package com.java.bukae.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.client.RestTemplate;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * <h2>애플리케이션 공통 인프라 설정 (RestTemplate 최적화)</h2>
 * <p>
 * Java 17 내장 HttpClient를 기반으로 하며, t3.small 등 저사양 인스턴스에서
 * 메모리 효율성을 극대화하고 타임아웃 예외를 방지하도록 설계되었습니다.
 * </p>
 */
@Slf4j
@Configuration
public class AppConfig {

    /**
     * <h3>RestTemplate 빈 등록</h3>
     * <b>수정 포인트:</b>
     * <ul>
     * <li>RestTemplateBuilder의 타임아웃 메서드 대신 Factory 내부 설정을 사용하여 리플렉션 에러(IllegalStateException) 해결</li>
     * <li>HTTP/2 프로토콜을 활성화하여 Gemini API 등 최신 API 와의 멀티플렉싱 통신 지원</li>
     * </ul>
     */
    @Bean
    public RestTemplate restTemplate(RestTemplateBuilder builder) {
        log.info("🌐 [인프라 설정] JdkClientHttpRequestFactory 기반 RestTemplate 초기화");

        return builder
                // 1. 요청 팩토리 주입: 타임아웃이 이미 구성된 팩토리를 사용하도록 설정
                .requestFactory(this::createJdkRequestFactory)

                // 2. 메시지 컨버터: 한글 깨짐 방지를 위한 UTF-8 설정
                .additionalMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8))

                // 3. 인터셉터나 추가 커스텀 설정이 필요할 경우 여기에 추가 가능
                .build();
    }

    /**
     * <h3>JDK 내장 HttpClient 기반 요청 팩토리 생성</h3>
     * <p>
     * RestTemplateBuilder가 내부적으로 setConnectTimeout을 호출할 때 발생하는 오류를 방지하기 위해,
     * 타임아웃 설정을 팩토리 생성 시점에 주입합니다.
     * </p>
     * * @return 타임아웃 및 HTTP/2가 설정된 JdkClientHttpRequestFactory
     */
    private JdkClientHttpRequestFactory createJdkRequestFactory() {
        // 1. HttpClient 수준의 설정 (Connection Timeout 및 Protocol)
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_2) // 성능 최적화: HTTP/2 우선
                .connectTimeout(Duration.ofSeconds(5)) // 연결 타임아웃: 5초
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        // 2. RequestFactory 수준의 설정 (Read Timeout)
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);

        // 중요: builder.connectTimeout() 대신 여기서 직접 설정하여 리플렉션 에러를 원천 차단합니다.
        factory.setReadTimeout(Duration.ofSeconds(60)); // 읽기 타임아웃: 60초 (LLM 응답 대기 시간 고려)

        return factory;
    }
}