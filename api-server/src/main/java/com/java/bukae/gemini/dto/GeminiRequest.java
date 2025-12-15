package com.java.bukae.gemini.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * [Gemini API 요청 DTO]
 * - Multi-modal (Text + Image) 지원
 * - Generation Config (JSON Mode) 지원
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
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

        // 텍스트 파트 생성 팩토리
        public static Part fromText(String text) {
            return Part.builder().text(text).build();
        }

        // 이미지 파트 생성 팩토리
        public static Part fromImage(String mimeType, String base64Data) {
            return Part.builder().inlineData(new InlineData(mimeType, base64Data)).build();
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InlineData {
        @JsonProperty("mime_type")
        private String mimeType;
        private String data; // Base64 Encoded
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GenerationConfig {
        @JsonProperty("response_mime_type")
        private String responseMimeType; // "application/json"
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SafetySetting {
        private String category;
        private String threshold;
    }
}