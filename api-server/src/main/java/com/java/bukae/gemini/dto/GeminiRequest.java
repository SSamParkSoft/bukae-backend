package com.java.bukae.gemini.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Google Gemini API 요청 객체 (v1beta)
 * - Multi-modal 지원 (Text + Image)
 * - JSON Mode 설정 지원
 * - Safety Setting 지원
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL) // null인 필드는 JSON에서 아예 제외
public class GeminiRequest {

    private List<Content> contents;

    @JsonProperty("generation_config")
    private GenerationConfig generationConfig;

    @JsonProperty("safety_settings")
    private List<SafetySetting> safetySettings;

    // --- Inner Classes ---

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Content {
        private List<Part> parts;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Part {
        private String text;

        @JsonProperty("inline_data")
        private InlineData inlineData;

        // 편의 메서드: 텍스트 파트 생성
        public static Part fromText(String text) {
            return Part.builder()
                    .text(text)
                    .build();
        }

        // 편의 메서드: 이미지 파트 생성
        public static Part fromImage(String mimeType, String base64Data) {
            return Part.builder()
                    .inlineData(new InlineData(mimeType, base64Data))
                    .build();
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InlineData {
        @JsonProperty("mime_type")
        private String mimeType;
        private String data;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GenerationConfig {
        @JsonProperty("response_mime_type")
        private String responseMimeType; // 예: "application/json"
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SafetySetting {
        private String category;  // 예: "HARM_CATEGORY_DANGEROUS_CONTENT"
        private String threshold; // 예: "BLOCK_ONLY_HIGH"
    }
}