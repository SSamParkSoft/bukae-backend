package com.java.bukae.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.java.bukae.external.gemini.dto.GeminiRequest;

import java.util.List;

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
                /**
                 * 검색 전용 모델 ID (예: gemini-2.5-flash-lite)
                 */
                private String search;
        }

        public static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_LOW_AND_ABOVE"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_LOW_AND_ABOVE"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_LOW_AND_ABOVE"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_LOW_AND_ABOVE"));

        public static final List<GeminiRequest.SafetySetting> RELAXED_SAFETY_SETTINGS = List.of(
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH"));

        public static final String EMBEDDING_MODEL_ID = "gemini-embedding-001";

        /**
         * 텍스트 생성 API URL을 반환합니다.
         */
        public String getGenerateContentUrl() {
                return "https://generativelanguage.googleapis.com/v1beta/models/" + model.getId() + ":generateContent";
        }

        /**
         * 검색용 텍스트 생성 API URL을 반환합니다.
         */
        public String getSearchGenerateContentUrl() {
                return "https://generativelanguage.googleapis.com/v1beta/models/" + model.getSearch()
                                + ":generateContent";
        }

        /**
         * 임베딩 API URL을 반환합니다.
         */
        public String getEmbeddingApiUrl() {
                return "https://generativelanguage.googleapis.com/v1beta/models/" + EMBEDDING_MODEL_ID
                                + ":embedContent";
        }
}
