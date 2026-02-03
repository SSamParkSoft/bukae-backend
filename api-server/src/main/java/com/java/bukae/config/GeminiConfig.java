package com.java.bukae.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * <h2>Gemini API 설정 (GeminiConfig)</h2>
 * <p>
 * application.yml의 `gemini` 프로퍼티를 매핑하는 설정 클래스입니다.
 * 하드코딩된 값을 제거하고, 환경별 구성을 용이하게 합니다.
 * </p>
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "gemini")
public class GeminiConfig {

    /**
     * Gemini API 인증 키
     */
    private ApiKey api;

    /**
     * 모델 설정
     */
    private Model model;

    @Getter
    @Setter
    public static class ApiKey {
        private String key;
    }

    @Getter
    @Setter
    public static class Model {
        /**
         * 기본 모델 ID (예: gemini-1.5-flash)
         */
        private String id;
    }
}
