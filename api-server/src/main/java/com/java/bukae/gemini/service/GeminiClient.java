package com.java.bukae.gemini.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.gemini.dto.GeminiRequest;
import com.java.bukae.gemini.dto.GeminiResponse;
import com.java.bukae.image.entity.ShortsScriptType;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Slf4j
@Service
public class GeminiClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;

    private static final String GEMINI_MODEL_ID = "gemini-2.5-flash";

    public GeminiClient(ObjectMapper objectMapper, @Value("${gemini.api.key}") String apiKey) {
        this.objectMapper = objectMapper;
        this.restTemplate = new RestTemplate();
        this.apiKey = apiKey;
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + GEMINI_MODEL_ID + ":generateContent?key=" + apiKey;
    }

    // 내부 스크립트 파싱용 클래스
    @Data
    public static class SceneScript {
        private int scene;
        private String script;
    }

    /**
     * 쇼츠 대본 생성 (이미지 분석 결과 + 상품 설명 + 스타일 적용)
     */
    public List<String> generateScript(String productDescription, List<String> imageAnalyses, ShortsScriptType scriptType) {
        // 1. 프롬프트 구성
        StringBuilder promptBuilder = new StringBuilder();

        // [Role Definition]
        promptBuilder.append("당신은 유튜브 쇼츠(Shorts) 광고 대본을 작성하는 전문 카피라이터입니다.\n");
        promptBuilder.append("주어진 상품 설명과 이미지 분석 결과를 바탕으로, 시청자의 구매 욕구를 자극하는 매력적인 대본을 작성해주세요.\n\n");
        promptBuilder.append("대본은 이미지당 한줄, 길어야 두 줄로 작성해야합니다.\n\n");

        // [Context: 상품 정보]
        promptBuilder.append("### 1. 상품 정보\n");
        promptBuilder.append(productDescription).append("\n\n");

        // [Style: 톤앤매너 & 오프닝]
        promptBuilder.append("### 2. 대본 스타일 가이드 (반드시 준수)\n");
        promptBuilder.append("- 스타일 컨셉: ").append(scriptType.getTitle()).append("\n");
        promptBuilder.append("- 말투 및 지침: ").append(scriptType.getPromptInstruction()).append("\n");
        promptBuilder.append("- **첫 문장(오프닝)은 다음 문구스타일 비슷하게 시작할 것**: \"").append(scriptType.getOpeningPhrase()).append("\"\n\n");

        // [Visuals: 이미지 분석 정보]
        promptBuilder.append("### 3. 장면별 이미지 분석 정보\n");
        promptBuilder.append("총 ").append(imageAnalyses.size()).append("개의 이미지가 순서대로 제공됩니다. 각 이미지 내용에 맞는 스크립트를 작성하세요.\n");
        for (int i = 0; i < imageAnalyses.size(); i++) {
            promptBuilder.append(String.format("- 이미지 %d 분석: %s\n", i + 1, imageAnalyses.get(i)));
        }
        promptBuilder.append("\n");

        // [Output Format: JSON 요청]
        promptBuilder.append("### 4. 출력 형식 (JSON Only)\n");
        promptBuilder.append("반드시 아래 JSON 포맷으로만 응답하세요. 잡담은 제외합니다.\n");
        promptBuilder.append("[\n");
        promptBuilder.append("  { \"scene\": 1, \"script\": \"...\" },\n");
        promptBuilder.append("  { \"scene\": 2, \"script\": \"...\" }\n");
        promptBuilder.append("]\n");

        // 2. 요청 객체 생성 (Builder 패턴 사용)
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(
                        GeminiRequest.Content.builder()
                                .parts(List.of(GeminiRequest.Part.fromText(promptBuilder.toString())))
                                .build()
                ))
                .generationConfig(new GeminiRequest.GenerationConfig("application/json")) // JSON 강제
                .safetySettings(List.of( // 안전 설정 완화 (창작물 생성용)
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
                        new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH")
                ))
                .build();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<GeminiRequest> httpEntity = new HttpEntity<>(requestBody, headers);

            ResponseEntity<GeminiResponse> responseEntity = restTemplate.exchange(
                    getApiUrl(), HttpMethod.POST, httpEntity, GeminiResponse.class
            );

            GeminiResponse response = responseEntity.getBody();
            if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
                throw new IllegalStateException("Gemini API 응답 없음 (Safety Filter 확인 필요)");
            }

            String jsonText = response.getCandidates().get(0).getContent().getParts().get(0).getText();
            jsonText = cleanJsonString(jsonText); // 혹시 모를 마크다운 제거

            List<SceneScript> sceneScripts = objectMapper.readValue(jsonText, new TypeReference<>() {});

            List<String> finalScripts = new ArrayList<>();
            for (SceneScript item : sceneScripts) {
                finalScripts.add(item.getScript());
            }

            // 개수 보정
            while (finalScripts.size() < imageAnalyses.size()) {
                finalScripts.add("");
            }
            return finalScripts;

        } catch (Exception e) {
            log.error("대본 생성 실패: {}", e.getMessage());
            return new ArrayList<>(Collections.nCopies(imageAnalyses.size(), ""));
        }
    }

    /**
     * 이미지 분석 (이미지 URL -> 텍스트 설명)
     */
    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("Gemini 분석 요청 시작: {}", imageUrl);

        try {
            // 1. 이미지 다운로드
            ResponseEntity<byte[]> imageResponse = restTemplate.getForEntity(imageUrl, byte[].class);
            byte[] imageBytes = imageResponse.getBody();

            if (imageBytes == null || imageBytes.length == 0) {
                throw new IllegalStateException("이미지가 비어있습니다.");
            }
            if (imageBytes.length > 5 * 1024 * 1024) {
                throw new IllegalArgumentException("이미지 용량이 너무 큽니다 (5MB 제한).");
            }

            String base64Image = Base64.getEncoder().encodeToString(imageBytes);

            // 2. MIME 타입 추론
            String mimeType = "image/jpeg";
            if (imageResponse.getHeaders().getContentType() != null) {
                mimeType = imageResponse.getHeaders().getContentType().toString();
            } else if (imageUrl.toLowerCase().endsWith(".png")) {
                mimeType = "image/png";
            } else if (imageUrl.toLowerCase().endsWith(".webp")) {
                mimeType = "image/webp";
            }

            // 3. 프롬프트 구성
            String prompt = String.format(
                    "다음은 '%s'라는 상품에 대한 설명입니다. 이 설명과 관련된 아래 이미지를 보고, " +
                            "이미지의 시각적 특징, 분위기, 주요 피사체를 상세하게 묘사해주세요.",
                    productDescription
            );

            // 4. 요청 객체 생성 (Multi-modal)
            GeminiRequest requestBody = GeminiRequest.builder()
                    .contents(List.of(
                            GeminiRequest.Content.builder()
                                    .parts(List.of(
                                            GeminiRequest.Part.fromText(prompt),
                                            GeminiRequest.Part.fromImage(mimeType, base64Image)
                                    ))
                                    .build()
                    ))
                    // 이미지 분석은 일반 텍스트 응답이므로 JSON 설정 불필요 (필요시 추가 가능)
                    .build();

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<GeminiRequest> httpEntity = new HttpEntity<>(requestBody, headers);

            ResponseEntity<GeminiResponse> responseEntity = restTemplate.exchange(
                    getApiUrl(), HttpMethod.POST, httpEntity, GeminiResponse.class
            );

            GeminiResponse response = responseEntity.getBody();
            if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
                throw new IllegalStateException("응답 없음");
            }
            return response.getCandidates().get(0).getContent().getParts().get(0).getText();

        } catch (Exception e) {
            log.error("이미지 분석 실패 (URL: {}): {}", imageUrl, e.getMessage());
            throw new RuntimeException("이미지 분석 중 오류가 발생했습니다.", e);
        }
    }

    private String cleanJsonString(String rawText) {
        String cleaned = rawText.trim();
        if (cleaned.startsWith("```json")) {
            cleaned = cleaned.substring(7);
        } else if (cleaned.startsWith("```")) {
            cleaned = cleaned.substring(3);
        }
        if (cleaned.endsWith("```")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3);
        }
        return cleaned.trim();
    }
}