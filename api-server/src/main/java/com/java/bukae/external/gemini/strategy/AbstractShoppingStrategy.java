package com.java.bukae.external.gemini.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import com.java.bukae.product.dto.SearchIntent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Slf4j
@RequiredArgsConstructor
public abstract class AbstractShoppingStrategy implements ShoppingStrategy {

    protected final GeminiProcessor processor;
    protected final ObjectMapper objectMapper;
    protected final String apiKey;
    protected final String modelId;

    protected static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_MEDIUM_AND_ABOVE"));

    protected String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    protected String callGeminiWithGrounding(String prompt, float temp) {
        GeminiRequest.Tool googleSearchTool = GeminiRequest.Tool.builder()
                .googleSearch(java.util.Collections.emptyMap())
                .build();

        GeminiRequest.GenerationConfig config = GeminiRequest.GenerationConfig.builder()
                .temperature(temp)
                .build();

        GeminiRequest request = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt)))
                        .build()))
                .tools(List.of(googleSearchTool))
                .generationConfig(config)
                .safetySettings(com.java.bukae.config.GeminiConfig.RELAXED_SAFETY_SETTINGS)
                .build();

        GeminiResponse response = processor.sendRequest(request, apiKey, getApiUrl(), "Grounding Search");

        if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
            log.warn("⚠️ [Gemini Grounding] 응답 값이 없습니다.");
            return "";
        }
        return response.getCandidates().get(0).getContent().getParts().get(0).getText();
    }

    protected String callGeminiText(String prompt, boolean isJson, float temp, String taskName) {
        GeminiRequest.GenerationConfig config = GeminiRequest.GenerationConfig.builder()
                .temperature(temp)
                .responseMimeType(isJson ? "application/json" : "text/plain")
                .build();

        GeminiRequest request = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt)))
                        .build()))
                .generationConfig(config)
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        GeminiResponse response = processor.sendRequest(request, apiKey, getApiUrl(), taskName);

        if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
            log.warn("⚠️ [Gemini API] 응답 값이 없거나 후보군(Candidates) 목록이 비어있습니다.");
            return "";
        }
        GeminiResponse.Candidate candidate = response.getCandidates().get(0);

        if (candidate.getContent() == null || candidate.getContent().getParts() == null
                || candidate.getContent().getParts().isEmpty()) {
            log.warn("⚠️ [Gemini API] 콘텐츠 내용이 비어있습니다. 종료 사유(FinishReason): {}", candidate.getFinishReason());
            return "";
        }
        return candidate.getContent().getParts().get(0).getText();
    }

    // Fallback 메서드 공통화
    protected SearchIntent createFallbackIntent(String userQuery) {
        return new SearchIntent(List.of(userQuery), userQuery, userQuery,
                List.of(new SearchIntent.KeywordPair(userQuery, userQuery)),
                "default", null, null, null, null, null, null);
    }
}
