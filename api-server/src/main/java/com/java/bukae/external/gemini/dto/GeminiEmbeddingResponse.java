package com.java.bukae.external.gemini.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * [Gemini Embedding API 응답 DTO]
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GeminiEmbeddingResponse {

    private Embedding embedding;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Embedding {
        private List<Float> values;
    }
}
