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

/**
 * Google Gemini API와 통신하는 클라이언트 서비스입니다.
 * - 텍스트 생성 (스크립트, 제목)
 * - 멀티모달 분석 (이미지 분석)
 * 기능을 수행합니다.
 */
@Slf4j
@Service
public class GeminiClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;
    private static final String GOOGLE_API_HEADER = "x-goog-api-key";

    // 안전 설정 상수 (모든 요청에 공통 적용)
    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH")
    );

    /**
     * 생성자 주입
     * RestTemplate은 외부 설정(Config)에서 타임아웃 등이 설정된 Bean을 주입받는 것이 좋습니다.
     */
    public GeminiClient(RestTemplate restTemplate,
                        ObjectMapper objectMapper,
                        @Value("${gemini.api.key}") String apiKey,
                        @Value("${gemini.model.id:gemini-1.5-flash}") String modelId) { // 기본값 설정
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    // 내부 스크립트 파싱용 클래스
    @Data
    public static class SceneScript {
        private int scene;
        private String script;
    }

    /**
     * [기능 1] 쇼츠 대본 생성
     * 상품 설명과 이미지 분석 결과를 바탕으로 JSON 포맷의 대본을 생성합니다.
     *
     * @param productDescription 상품 상세 설명
     * @param imageAnalyses      각 이미지에 대한 AI 분석 텍스트 리스트
     * @param scriptType         원하는 대본 스타일 (Enum)
     * @return 씬별 스크립트 리스트
     */
    public List<String> generateScript(String productDescription, List<String> imageAnalyses, ShortsScriptType scriptType) {
        // 1. 프롬프트 구성
        StringBuilder prompt = new StringBuilder();

        // [Role & Goal]
        prompt.append("당신은 유튜브 쇼츠(Shorts) 광고 대본을 작성하는 전문 카피라이터입니다.\n")
                .append("주어진 상품 설명과 이미지 분석 결과를 바탕으로, 시청자의 구매 욕구를 자극하는 매력적인 대본을 작성해주세요.\n\n")
                .append("대본은 이미지당 한 줄, 길어야 두 줄로 짧고 간결하게 작성해야 합니다.\n\n");

        // [Context]
        prompt.append("### 1. 상품 정보\n").append(productDescription).append("\n\n");

        // [Style Guide]
        prompt.append("### 2. 스타일 가이드\n")
                .append("- 컨셉: ").append(scriptType.getTitle()).append("\n")
                .append("- 지침: ").append(scriptType.getPromptInstruction()).append("\n")
                .append("- **오프닝 문구**: \"").append(scriptType.getOpeningPhrase()).append("\" 와 비슷한 느낌으로 시작하세요.\n\n");

        // [Visual Context]
        prompt.append("### 3. 장면별 이미지 분석\n");
        for (int i = 0; i < imageAnalyses.size(); i++) {
            prompt.append(String.format("- Scene %d (이미지): %s\n", i + 1, imageAnalyses.get(i)));
        }
        prompt.append("\n");

        // [Output Format]
        prompt.append("### 4. 출력 형식 (JSON)\n")
                .append("반드시 아래 JSON 포맷으로만 응답하세요. 마크다운이나 잡담은 제외합니다.\n")
                .append("[\n  { \"scene\": 1, \"script\": \"...\" },\n  { \"scene\": 2, \"script\": \"...\" }\n]\n");

        // 2. 요청 객체 생성
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt.toString())))
                .generationConfig(new GeminiRequest.GenerationConfig("application/json")) // JSON Mode
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        try {
            // 3. API 호출
            GeminiResponse response = sendGeminiRequest(requestBody);
            String jsonText = extractText(response);

            // 4. 결과 파싱
            jsonText = cleanJsonString(jsonText);
            List<SceneScript> sceneScripts = objectMapper.readValue(jsonText, new TypeReference<>() {});

            List<String> finalScripts = new ArrayList<>();
            for (SceneScript item : sceneScripts) {
                finalScripts.add(item.getScript());
            }

            // 개수 보정 (이미지 개수보다 적게 생성된 경우 빈 문자열 채움)
            while (finalScripts.size() < imageAnalyses.size()) {
                finalScripts.add("");
            }
            return finalScripts;

        } catch (Exception e) {
            log.error("❌ 대본 생성 실패: {}", e.getMessage());
            // 실패 시 빈 리스트 반환하여 전체 프로세스가 죽는 것 방지 (Fallback)
            return new ArrayList<>(Collections.nCopies(imageAnalyses.size(), ""));
        }
    }

    /**
     * [기능 2] 이미지 분석
     * 이미지 URL을 받아 해당 이미지의 시각적 특징을 텍스트로 묘사합니다.
     *
     * @param imageUrl           분석할 이미지 URL
     * @param productDescription 상품 설명 (문맥 제공용)
     * @return 이미지 묘사 텍스트
     */
    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ 이미지 분석 요청: {}", imageUrl);

        try {
            // 1. 이미지 다운로드 및 Base64 인코딩
            String base64Image = downloadAndEncodeImage(imageUrl);
            String mimeType = guessMimeType(imageUrl);

            // 2. 프롬프트 구성
            String prompt = String.format(
                    "다음은 '%s'라는 상품에 대한 설명입니다. 이 설명과 관련된 이미지를 보고, " +
                            "이미지의 시각적 특징, 분위기, 주요 피사체를 상세하게 묘사해주세요.",
                    productDescription
            );

            // 3. 요청 객체 생성 (Multi-modal)
            GeminiRequest requestBody = GeminiRequest.builder()
                    .contents(List.of(
                            GeminiRequest.Content.builder()
                                    .parts(List.of(
                                            GeminiRequest.Part.fromText(prompt),
                                            GeminiRequest.Part.fromImage(mimeType, base64Image)
                                    ))
                                    .build()
                    ))
                    .safetySettings(DEFAULT_SAFETY_SETTINGS)
                    .build();

            // 4. API 호출
            GeminiResponse response = sendGeminiRequest(requestBody);
            return extractText(response);

        } catch (Exception e) {
            log.error("❌ 이미지 분석 실패 (URL: {}): {}", imageUrl, e.getMessage());
            throw new RuntimeException("이미지 분석 중 오류가 발생했습니다.", e);
        }
    }

    /**
     * [기능 3] 영상 제목 생성
     * 상품 설명과 전체 대본을 바탕으로 클릭률 높은 제목을 생성합니다.
     */
    @SuppressWarnings("StringBufferReplaceableByString")
    public String generateVideoTitle(String productDescription, String fullScript) {
        StringBuilder prompt = new StringBuilder();

        prompt.append("당신은 유튜브 썸네일과 제목을 전문으로 뽑는 '어그로 장인'이자 전문 카피라이터입니다.\n")
                .append("주어진 상품 정보와 영상 대본을 읽고, 클릭률(CTR)을 폭발시킬 수 있는 영상 제목 1개를 만들어주세요.\n\n")
                .append("### 1. 상품 정보\n").append(productDescription).append("\n\n")
                .append("### 2. 영상 전체 대본\n").append(fullScript).append("\n\n")
                .append("### 3. 가이드\n")
                .append("- 15~30자 이내로 짧고 강렬하게.\n")
                .append("- 호기심 자극, 이득 강조, 충격적인 사실 전달.\n")
                .append("- 이모지(🔥, ✨) 1개 허용.\n")
                .append("- 설명 없이 **오직 제목 텍스트만** 출력하세요.\n");

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt.toString())))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        try {
            GeminiResponse response = sendGeminiRequest(requestBody);
            return extractText(response).trim();
        } catch (Exception e) {
            log.error("❌ 영상 제목 생성 실패: {}", e.getMessage());
            // Fallback 제목 반환
            return productDescription.substring(0, Math.min(20, productDescription.length())) + "... 홍보 영상";
        }
    }

    // ========================================================================
    // Helper Methods (중복 제거 및 유틸리티)
    // ========================================================================

    /**
     * 공통 Gemini API 호출 메서드
     */
    private GeminiResponse sendGeminiRequest(GeminiRequest requestBody) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        // noinspection HttpStandardHeader
        headers.set(GOOGLE_API_HEADER, apiKey);

        HttpEntity<GeminiRequest> httpEntity = new HttpEntity<>(requestBody, headers);

        ResponseEntity<GeminiResponse> responseEntity = restTemplate.exchange(
                getApiUrl(), HttpMethod.POST, httpEntity, GeminiResponse.class
        );

        GeminiResponse response = responseEntity.getBody();
        if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
            throw new IllegalStateException("Gemini API 응답 없음 (Safety Filter에 걸렸을 가능성 있음)");
        }
        return response;
    }

    private GeminiRequest.Content createContent(String text) {
        return GeminiRequest.Content.builder()
                .parts(List.of(GeminiRequest.Part.fromText(text)))
                .build();
    }

    private String extractText(GeminiResponse response) {
        return response.getCandidates().get(0).getContent().getParts().get(0).getText();
    }

    private String downloadAndEncodeImage(String imageUrl) {
        ResponseEntity<byte[]> imageResponse = restTemplate.getForEntity(imageUrl, byte[].class);
        byte[] imageBytes = imageResponse.getBody();

        if (imageBytes == null || imageBytes.length == 0) {
            throw new IllegalStateException("이미지가 비어있습니다.");
        }
        if (imageBytes.length > 10 * 1024 * 1024) { // 10MB 제한 (Gemini 한도 내)
            throw new IllegalArgumentException("이미지 용량이 너무 큽니다 (10MB 제한).");
        }
        return Base64.getEncoder().encodeToString(imageBytes);
    }

    private String guessMimeType(String imageUrl) {
        String lower = imageUrl.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".heic")) return "image/heic";
        if (lower.endsWith(".heif")) return "image/heif";
        return "image/jpeg"; // Default
    }

    private String cleanJsonString(String rawText) {
        String cleaned = rawText.trim();
        // 마크다운 코드 블록 제거 (```json ... ```)
        if (cleaned.startsWith("```")) {
            int firstNewline = cleaned.indexOf('\n');
            if (firstNewline > -1) {
                cleaned = cleaned.substring(firstNewline + 1);
            }
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.substring(0, cleaned.length() - 3);
            }
        }
        return cleaned.trim();
    }
}