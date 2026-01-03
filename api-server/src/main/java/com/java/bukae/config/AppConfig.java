package com.java.bukae.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.client.RestTemplate;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * <h2>애플리케이션 인프라 설정 (AppConfig)</h2>
 * <p>
 * HTTP 클라이언트(RestTemplate) 등 전사 공통으로 사용되는 인프라 빈을 정의합니다.<br>
 * Java 17의 {@link HttpClient} (HTTP/2 지원)를 팩토리로 사용하여 성능을 최적화했습니다.
 * </p>
 * <p>
 * <b>주요 전략: 타임아웃 세분화 (Timeout Segmentation)</b><br>
 * 목적에 따라 타임아웃을 다르게 설정하여 외부 의존성 장애 시 시스템의 회복 탄력성을 보장합니다.
 * </p>
 */
@Slf4j
@Configuration
public class AppConfig {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    /**
     * <h3>[기본] 일반용 RestTemplate</h3>
     * <p>
     * 별도의 타임아웃 요구사항이 없는 일반적인 HTTP 통신에 사용됩니다.
     * 안전성을 위해 기본 10초의 읽기 타임아웃을 적용합니다.
     * </p>
     *
     * @param builder Spring Boot가 제공하는 빌더
     * @return 타임아웃 10초가 설정된 RestTemplate
     */
    @Bean
    @Primary
    public RestTemplate restTemplate(RestTemplateBuilder builder) {
        return createRestTemplate(builder, Duration.ofSeconds(10), "Default");
    }

    /**
     * <h3>[고속] 쇼핑몰 검색 API용 RestTemplate</h3>
     * <p>
     * <b>전략: Fail-Fast (빠른 실패)</b><br>
     * 사용자 경험(UX) 최적화를 위해 외부 쇼핑몰의 응답 지연을 허용하지 않습니다.
     * 3초 이내에 응답이 없으면 즉시 연결을 끊고 예외를 발생시켜, 시스템 자원 고갈을 방지합니다.
     * </p>
     *
     * @param builder Spring Boot가 제공하는 빌더
     * @return 타임아웃 3초(Connect/Read)가 설정된 RestTemplate
     */
    @Bean("apiRestTemplate")
    public RestTemplate apiRestTemplate(RestTemplateBuilder builder) {
        return createRestTemplate(builder, Duration.ofSeconds(3), "FastAPI(Shopping)");
    }

    /**
     * <h3>[AI] Gemini 연동용 RestTemplate</h3>
     * <p>
     * <b>전략: Sufficient Wait (충분한 대기)</b><br>
     * LLM(Large Language Model)의 추론 및 텍스트 생성 시간을 고려하여
     * 일반적인 API보다 긴 대기 시간을 허용합니다. 단, 15초를 임계치로 두어
     * 무한 대기 상태(Hanging)를 방지합니다.
     * </p>
     *
     * @param builder Spring Boot가 제공하는 빌더
     * @return 타임아웃 15초가 설정된 RestTemplate
     */
    @Bean("geminiRestTemplate")
    public RestTemplate geminiRestTemplate(RestTemplateBuilder builder) {
        return createRestTemplate(builder, Duration.ofSeconds(15), "Gemini(AI)");
    }

    private RestTemplate createRestTemplate(RestTemplateBuilder builder, Duration readTimeout, String name) {
        log.info("🌐 [인프라] RestTemplate({}) 초기화 | ReadTimeout: {}초", name, readTimeout.getSeconds());

        return builder
                .requestFactory(() -> createJdkRequestFactory(readTimeout))
                .additionalMessageConverters(
                        new StringHttpMessageConverter(java.util.Objects.requireNonNull(StandardCharsets.UTF_8)))
                .build();
    }

    private JdkClientHttpRequestFactory createJdkRequestFactory(Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_2)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.util.Objects.requireNonNull(httpClient));
        factory.setReadTimeout(java.util.Objects.requireNonNull(readTimeout));
        return factory;
    }
}