package com.java.bukae.gemini.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

@Getter
@AllArgsConstructor
public class GeminiRequest {
    private List<Content> contents;

    @Getter
    @AllArgsConstructor
    public static class Content {
        private List<Part> parts;
    }

    @Getter
    @JsonInclude(JsonInclude.Include.NON_NULL) // 필드가 null이면 JSON 변환 시 제외
    public static class Part {
        private String text;
        private InlineData inline_data;

        // 텍스트 파트 생성을 위한 정적 팩토리 메소드
        public static Part fromText(String text) {
            Part part = new Part();
            part.text = text;
            return part;
        }

        // 이미지 파트 생성을 위한 정적 팩토리 메소드
        public static Part fromImage(String mimeType, String base64Data) {
            Part part = new Part();
            part.inline_data = new InlineData(mimeType, base64Data);
            return part;
        }
    }

    @Getter
    @AllArgsConstructor
    public static class InlineData {
        private String mime_type;
        private String data;
    }
}
