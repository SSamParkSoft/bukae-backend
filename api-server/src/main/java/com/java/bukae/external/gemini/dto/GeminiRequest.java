package com.java.bukae.external.gemini.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * [Gemini API 요청 DTO]
 * - Multi-modal (Text + Image) 및 텍스트 생성 파라미터 제어 지원
 * - JSON 모드 및 생성 환경(Temperature 등) 최적화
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

    // [Google Search Grounding]
    private List<Tool> tools;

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

        public static Part fromText(String text) {
            return Part.builder().text(text).build();
        }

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
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GenerationConfig {
        @JsonProperty("response_mime_type")
        private String responseMimeType; // "application/json"

        private Float temperature; // 0.0 ~ 2.0 (창의성 조절)

        @JsonProperty("top_p")
        private Float topP;

        @JsonProperty("max_output_tokens")
        private Integer maxOutputTokens; // 응답 텍스트 최대 길이
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SafetySetting {
        private String category;
        private String threshold;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Tool {
        @JsonProperty("google_search")
        private GoogleSearch googleSearch;
    }

    @Data
    @Builder
    @NoArgsConstructor
    public static class GoogleSearch {
        // Empty object acts as a flag for Google Search Grounding
    }
}