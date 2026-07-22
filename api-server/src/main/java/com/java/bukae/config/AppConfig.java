package com.java.bukae.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.RestClient;
import com.java.bukae.user.config.TossPaymentsProperties;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.net.URI;
import java.util.Objects;

/**
 * <h2>애플리케이션 인프라 설정 (AppConfig)</h2>
 * <p>
 * HTTP 클라이언트(RestTemplate) 등 전사 공통으로 사용되는 인프라 빈을 정의합니다.<br>
 * Java 표준 {@link HttpClient} (HTTP/2 지원)를 팩토리로 사용하여 성능을 최적화했습니다.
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
    public static final Duration TOSS_REST_READ_TIMEOUT = Duration.ofSeconds(65);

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

    @Bean(name = "tossRestClient")
    public RestClient tossRestClient(TossPaymentsProperties properties) {
        URI apiBaseUrl = Objects.requireNonNull(properties.apiBaseUrl(),
                "Toss API base URL must be configured");
        return RestClient.builder()
                .baseUrl(apiBaseUrl.toString())
                .requestFactory(createJdkRequestFactory(TOSS_REST_READ_TIMEOUT))
                .build();
    }

    @Bean(name = "slackRestTemplate")
    public RestTemplate slackRestTemplate(
            RestTemplateBuilder builder,
            @Value("${app.slack.timeout-seconds:2}") long timeoutSeconds
    ) {
        return createRestTemplate(builder, Duration.ofSeconds(timeoutSeconds), "Slack");
    }

    @Bean(name = "prometheusRestTemplate")
    public RestTemplate prometheusRestTemplate(
            RestTemplateBuilder builder,
            @Value("${app.monitoring.prometheus.timeout-millis:1500}") long timeoutMillis
    ) {
        long boundedTimeoutMillis = Math.max(timeoutMillis, 250L);
        return createRestTemplate(builder, Duration.ofMillis(boundedTimeoutMillis), "Prometheus");
    }

    @Bean(name = "lokiRestTemplate")
    public RestTemplate lokiRestTemplate(
            RestTemplateBuilder builder,
            @Value("${app.monitoring.loki.timeout-millis:1500}") long timeoutMillis
    ) {
        long boundedTimeoutMillis = Math.max(timeoutMillis, 250L);
        return createRestTemplate(builder, Duration.ofMillis(boundedTimeoutMillis), "Loki");
    }

    private RestTemplate createRestTemplate(RestTemplateBuilder builder, Duration readTimeout, String name) {
        log.info("[인프라] RestTemplate({}) 초기화 | ReadTimeout: {}초", name, readTimeout.getSeconds());

        return builder
                .requestFactory(() -> createJdkRequestFactory(readTimeout))
                .additionalMessageConverters(
                        new StringHttpMessageConverter(Objects.requireNonNull(StandardCharsets.UTF_8)))
                .build();
    }

    private JdkClientHttpRequestFactory createJdkRequestFactory(Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_2)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                Objects.requireNonNull(httpClient));
        factory.setReadTimeout(Objects.requireNonNull(readTimeout));
        return factory;
    }
}
