package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.GeminiConfig;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * <h2>Gemini 비전 분석기 (Multimodal)</h2>
 * <p>
 * 이미지를 입력받아 영상 제작 관점에서의 감정(Mood), 마케팅 포인트 등을 분석합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeminiVisionAnalyzer {

    private final GeminiProcessor processor;
    private final ObjectMapper objectMapper;
    private final GeminiConfig geminiConfig;

    private static final float TEMP_ANALYTICAL = 0.4f;

    /**
     * <b>[이미지 정밀 분석 (Multimodal)]</b>
     * <p>
     * 이미지를 단순 묘사하는 것을 넘어, 영상 제작 관점에서의 <b>감정(Mood)</b>과 <b>마케팅 포인트</b>를 추출합니다.
     * AI 모델에게 "쇼핑 쇼츠 전문 비주얼 디렉터" 페르소나를 부여합니다.
     * </p>
     *
     * @param imageUrl           분석할 이미지 URL
     * @param productDescription 상품 설명 (분석의 문맥을 제공하기 위함)
     * @return 분석 결과 포맷 문자열 (시각적 묘사, 분위기, 마케팅 포인트, 추천 자막 등 포함)
     */
    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ [AI 이미지 분석] URL: {}", imageUrl);
        GeminiProcessor.ImagePayload payload = processor.downloadImage(imageUrl);

        // [프롬프트 고도화] 단순 묘사를 넘어 영상 제작용 메타데이터 추출 요청
        String inputJson = safeSerialize(Map.of("productDescription", productDescription));

        String prompt = """
                당신은 **'쇼핑 쇼츠(Shorts) 전문 비주얼 디렉터'**입니다.
                제공된 이미지를 분석하여 영상 제작에 필요한 핵심 메타데이터를 추출하세요.

                ### 🎯 분석 목표
                이미지의 시각적 요소뿐만 아니라, 이 장면이 시청자에게 주는 **'감정'**과 **'마케팅 소구 포인트'**를 찾아야 합니다.

                ### 📋 입력 정보 (JSON)
                %s

                ### 📤 출력 형식 (Strict JSON)
                {
                  "description": "이미지의 객관적인 시각적 묘사 (20자 내외)",
                  "mood": "이미지가 주는 분위기나 감정 (예: 따뜻함, 긴박함, 고급스러움)",
                  "marketingHook": "이 장면을 통해 어필할 수 있는 상품의 장점이나 문제 해결 포인트",
                  "overlayText": "이 장면 위에 띄우면 좋을 짧은 자막 추천 (5자 이내)"
                }
                """.formatted(inputJson);

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt),
                                GeminiRequest.Part.fromImage(payload.mimeType(),
                                        payload.base64Data())))
                        .build()))
                .generationConfig(GeminiRequest.GenerationConfig.builder()
                        .temperature(TEMP_ANALYTICAL) // 분석은 다소 정확해야 하므로 낮춤
                        .responseMimeType("application/json") // JSON 강제
                        .build())
                .safetySettings(GeminiConfig.DEFAULT_SAFETY_SETTINGS)
                .build();

        try {
            GeminiResponse response = processor.sendRequest(requestBody, geminiConfig.getApi().getKey(),
                    geminiConfig.getGenerateContentUrl(), "이미지 정밀 분석");
            String jsonText = processor.extractTextFromResponse(response);

            // JSON 파싱 후 기존 문자열 반환 규격("묘사" 형태)에 맞춰 포맷팅
            JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

            String desc = root.path("description").asText("설명 없음");
            String mood = root.path("mood").asText("-");
            String hook = root.path("marketingHook").asText("-");
            String overlay = root.path("overlayText").asText("");

            return String.format("""
                    - 시각적 묘사: %s
                    - 분위기/감정: %s
                    - 마케팅 포인트: %s
                    - 추천 자막: "%s"
                    """, desc, mood, hook, overlay).trim();

        } catch (Exception e) {
            log.warn("⚠️ [이미지 분석 파싱 실패] Raw Text로 대체합니다.", e);
            return "이미지 분석 데이터 추출 실패 (기본 묘사 모드)";
        }
    }

    private String safeSerialize(Object object) {
        try {
            return objectMapper.writeValueAsString(object);
        } catch (Exception e) {
            log.warn("⚠️ JSON 직렬화 실패: {}", e.getMessage());
            return String.valueOf(object);
        }
    }
}
