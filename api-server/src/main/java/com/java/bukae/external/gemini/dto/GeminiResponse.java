package com.java.bukae.external.gemini.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * [Gemini API 응답 DTO]
 * Lombok 어노테이션을 추가하여 "값이 대입되지 않음" 경고를 제거하고,
 * Jackson이 객체를 더 원활하게 생성할 수 있도록 돕습니다.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GeminiResponse {

    private List<Candidate> candidates;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Candidate {
        private Content content;
        private String finishReason;
        private List<SafetyRating> safetyRatings;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SafetyRating {
        private String category;
        private String probability;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Content {
        private List<Part> parts;
        private String role;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Part {
        private String text;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ScriptSegment {
        private int scene;
        private String script;
        private String actionGuide;
        private Double duration;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ScriptOnlySegment {
        private int scene;
        private String script;
        private Double duration;
    }
}