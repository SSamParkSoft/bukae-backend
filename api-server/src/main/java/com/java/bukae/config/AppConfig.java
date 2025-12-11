package com.java.bukae.config;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Configuration
public class AppConfig {

    /**
     * RestTemplate 빈 등록
     * 이제 GeminiClient 등에서 @RequiredArgsConstructor로 주입받을 수 있습니다.
     */
    @Bean
    public RestTemplate restTemplate(RestTemplateBuilder builder) {
        return builder.connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(60))    // 응답 대기 60초 (AI 생성은 오래 걸릴 수 있음)
                .build();
    }
}