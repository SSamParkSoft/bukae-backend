package com.java.bukae.config;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Configuration
public class AppConfig {

    /**
     * 외부 API 호출을 위한 RestTemplate 빈 등록.
     * <p>
     * <b>설정 주요 포인트:</b>
     * <ul>
     * <li><b>Timeouts:</b> AI 모델(Gemini 등)의 응답 속도를 고려하여 ReadTimeout을 넉넉하게(60초) 잡습니다.</li>
     * <li><b>Encoding:</b> 응답 본문의 한글 깨짐 방지를 위해 UTF-8을 강제합니다.</li>
     * </ul>
     * </p>
     */
    @Bean
    public RestTemplate restTemplate(RestTemplateBuilder builder) {
        return builder.connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(60))    // 데이터 수신 최대 60초 (LLM 지연 대비)
                .additionalMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8)) // UTF-8 강제
                .build();
    }
}