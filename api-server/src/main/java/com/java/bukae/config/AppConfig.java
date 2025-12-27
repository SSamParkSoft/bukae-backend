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
 * <h2>애플리케이션 공통 인프라 설정 (RestTemplate 표준)</h2>
 * <p>
 * 자바 17 내장 HttpClient를 엔진으로 사용하여 외부 의존성 없이 고성능 통신 환경을 구축합니다.
 * t3.small 인스턴스의 자원 제약 상황을 고려하여 경량화된 설정을 채택하였습니다.
 * </p>
 */
@Slf4j
@Configuration
public class AppConfig {

    /**
     * <h3>외부 API 호출을 위한 RestTemplate 설정</h3>
     * <b>현업 실무급 최적화 포인트:</b>
     * <ul>
     * <li><b>Engine:</b> JDK 17 내장 HttpClient 활용 (Apache 라이브러리 미사용으로 메모리 절약)</li>
     * <li><b>Protocol:</b> HTTP/2 지원으로 Gemini 및 최신 API 와의 통신 효율 극대화</li>
     * <li><b>Timeout:</b> 연결(5초)과 읽기(60초) 타임아웃을 분리하여 LLM 지연 시간에 대응</li>
     * <li><b>Encoding:</b> 모든 문자열 응답에 대해 UTF-8 인코딩을 강제하여 한글 깨짐 방지</li>
     * </ul>
     *
     * @return 설정이 완료된 RestTemplate 빈
     */
    @Bean
    public RestTemplate restTemplate(RestTemplateBuilder builder) {
        log.info("🌐 [인프라 설정] 자바 17 내장 엔진 기반 RestTemplate 구동");

        return builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(60))

                // 2. 메시지 컨버터: 한글 무결성을 위한 UTF-8 우선 순위 설정
                .additionalMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8))

                // 3. 요청 팩토리: JDK 17 내장 HttpClient 주입 (심볼 에러 해결 핵심 ✨)
                .requestFactory(this::createJdkRequestFactory)

                .build();
    }

    /**
     * JDK 내장 HttpClient 기반의 요청 팩토리 생성
     * <p>별도 라이브러리 없이 자바 표준 기술만 사용하여 런타임 안정성을 확보합니다.</p>
     */
    private JdkClientHttpRequestFactory createJdkRequestFactory() {
        // 자바 11부터 도입되어 자바 17에서 완성된 표준 HttpClient
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_2) // HTTP/2 우선 사용
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        return new JdkClientHttpRequestFactory(httpClient);
    }
}