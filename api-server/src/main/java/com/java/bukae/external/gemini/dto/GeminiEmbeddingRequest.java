package com.java.bukae.external.gemini.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * [Gemini Embedding API 요청 DTO]
 * /v1beta/models/embedding-001:embedContent
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GeminiEmbeddingRequest {

    private String model;
    private Content content;

    @JsonProperty("task_type")
    private String taskType; // RETRIEVAL_DOCUMENT, RETRIEVAL_QUERY etc.

    @JsonProperty("title")
    private String title; // Optional, for retrieval_document

    @JsonProperty("outputDimensionality")
    private Integer outputDimensionality; // Optional, default 768

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Content {
        private List<Part> parts;

        public static Content fromText(String text) {
            return Content.builder()
                    .parts(List.of(new Part(text)))
                    .build();
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Part {
        private String text;
    }
}
