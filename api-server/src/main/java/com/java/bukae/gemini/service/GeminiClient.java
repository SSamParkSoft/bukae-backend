package com.java.bukae.gemini.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.gemini.dto.GeminiRequest;
import com.java.bukae.gemini.dto.GeminiResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Slf4j
@Service
public class GeminiClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;

    private static final String GOOGLE_API_HEADER = "x-goog-api-key";

    // [안전 설정]
    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH")
    );

    public GeminiClient(RestTemplate restTemplate,
                        ObjectMapper objectMapper,
                        @Value("${gemini.api.key}") String apiKey,
                        @Value("${gemini.model.id:gemini-2.5-flash}") String modelId) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    @Data
    public static class SceneScript {
        private int scene;
        private String script;
    }

    /**
     * [기능 1] 쇼츠 대본 생성
     * 리팩토링 Point: 예외를 삼키지 않고 BusinessException 으로 전파하여 ControllerAdvice가 처리하도록 변경
     */
    public List<String> generateScript(String productDescription, List<String> imageAnalyses, ShortsScriptType scriptType) {
        // 1. 프롬프트 구성
        StringBuilder prompt = new StringBuilder();
        prompt.append("당신은 유튜브 쇼츠(Shorts) 광고 대본을 작성하는 전문 카피라이터입니다.\n")
                .append("주어진 상품 설명과 이미지 분석 결과를 바탕으로, 시청자의 구매 욕구를 자극하는 대본을 작성하세요.\n\n")
                .append("### 1. 상품 정보\n").append(productDescription).append("\n\n")
                .append("### 2. 스타일 가이드\n")
                .append("- 컨셉: ").append(scriptType.getTitle()).append("\n")
                .append("- 지침: ").append(scriptType.getPromptInstruction()).append("\n")
                .append("- **오프닝**: \"").append(scriptType.getOpeningPhrase()).append("\" 느낌으로 시작.\n")
                .append("- **길이**: 각 씬당 1~2문장으로 짧고 임팩트 있게.\n\n")
                .append("### 3. 장면별 이미지 분석\n");

        for (int i = 0; i < imageAnalyses.size(); i++) {
            prompt.append(String.format("- Scene %d: %s\n", i + 1, imageAnalyses.get(i)));
        }

        prompt.append("\n### 4. 출력 형식 (JSON)\n")
                .append("반드시 아래 JSON 배열 포맷으로만 응답하세요. (마크다운 코드 블록 제외)\n")
                .append("[\n  { \"scene\": 1, \"script\": \"...\" },\n  { \"scene\": 2, \"script\": \"...\" }\n]\n");

        // 2. 요청 객체 생성
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt.toString())))
                .generationConfig(new GeminiRequest.GenerationConfig("application/json"))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        // 3. API 호출
        GeminiResponse response = sendGeminiRequest(requestBody);
        String jsonText = extractText(response);

        // 4. 결과 파싱 (파싱 실패 시 BusinessException 발생)
        try {
            jsonText = cleanJsonString(jsonText);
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

        } catch (JsonProcessingException e) {
            log.error("❌ JSON 파싱 실패: {}", jsonText, e);
            // 외부 API 응답 형식이 이상한 경우이므로 EXTERNAL_API_ERROR로 처리
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * [기능 2] 이미지 분석
     * 리팩토링 Point: RuntimeException 대신 명확한 에러 코드 사용
     */
    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ 이미지 분석 요청: {}", imageUrl);

        // 1. 이미지 다운로드 및 인코딩 (내부에서 예외 처리됨)
        String base64Image = downloadAndEncodeImage(imageUrl);
        String mimeType = guessMimeType(imageUrl);

        // 2. 프롬프트 구성
        String prompt = String.format(
                "이 이미지는 '%s' 상품 관련 사진입니다. 이미지의 시각적 특징, 분위기, 주요 피사체를 묘사해주세요.",
                productDescription
        );

        // 3. 요청 생성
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
    }

    /**
     * [기능 3] 영상 제목 생성
     * 리팩토링 Point: Fallback(기본값 반환)을 제거하고 예외를 던지거나,
     * 꼭 필요하다면 Fallback 로직을 유지하되 로그를 명확히 남김.
     * 여기서는 '전문가 모드'로서, API 오류는 클라이언트에게 알리는 방향(예외 발생)으로 수정합니다.
     */
    public String generateVideoTitle(String productDescription, String fullScript) {
        String prompt = """
            당신은 유튜브 썸네일/제목 전문 '어그로 장인'입니다.
            상품 정보와 대본을 보고, 클릭을 유도하는 제목 1개를 만드세요.

            ### 가이드
            - 20자 이내, 강렬하고 짧게.
            - 호기심 자극, 이득 강조.
            - 이모지(🔥, ✨) 1개 포함 가능.
            - 설명 없이 **제목 텍스트만** 출력.

            ### 상품 정보: %s
            ### 대본 내용: %s
            """.formatted(productDescription, fullScript);

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt)))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        GeminiResponse response = sendGeminiRequest(requestBody);
        return extractText(response).trim();
    }

    // ========================================================================
    // Private Helper Methods
    // ========================================================================

    private GeminiResponse sendGeminiRequest(GeminiRequest requestBody) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(GOOGLE_API_HEADER, apiKey);

        HttpEntity<GeminiRequest> httpEntity = new HttpEntity<>(requestBody, headers);

        try {
            ResponseEntity<GeminiResponse> responseEntity = restTemplate.exchange(
                    getApiUrl(), HttpMethod.POST, httpEntity, GeminiResponse.class
            );

            GeminiResponse response = responseEntity.getBody();
            if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
                log.error("Gemini API Empty Response: {}", response);
                // API는 성공했으나 내용이 없는 경우 (주로 Safety Filter)
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
            }
            return response;

        } catch (RestClientException e) {
            log.error("❌ Gemini API 통신 오류: {}", e.getMessage());
            // RestTemplate 통신 오류 (타임아웃, 4xx, 5xx 등)
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private GeminiRequest.Content createContent(String text) {
        return GeminiRequest.Content.builder()
                .parts(List.of(GeminiRequest.Part.fromText(text)))
                .build();
    }

    private String extractText(GeminiResponse response) {
        try {
            return response.getCandidates().get(0).getContent().getParts().get(0).getText();
        } catch (NullPointerException | IndexOutOfBoundsException e) {
            log.error("❌ 응답 텍스트 추출 실패: 구조 불일치");
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private String downloadAndEncodeImage(String imageUrl) {
        try {
            ResponseEntity<byte[]> response = restTemplate.getForEntity(imageUrl, byte[].class);
            byte[] bytes = response.getBody();

            if (bytes == null || bytes.length == 0) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE); // 빈 이미지
            }
            if (bytes.length > 10 * 1024 * 1024) {
                // 이미지 크기 초과는 클라이언트의 잘못된 입력으로 간주
                log.warn("이미지 용량 초과: {} bytes", bytes.length);
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
            }

            return Base64.getEncoder().encodeToString(bytes);

        } catch (RestClientException e) {
            log.error("❌ 이미지 다운로드 실패: {}", imageUrl);
            // 이미지를 가져오는 과정의 실패는 외부 리소스 문제
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    private String guessMimeType(String imageUrl) {
        String lower = imageUrl.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        // 기본값 jpeg
        return "image/jpeg";
    }

    private String cleanJsonString(String rawText) {
        String cleaned = rawText.trim();
        if (cleaned.startsWith("```")) {
            int firstNewline = cleaned.indexOf('\n');
            if (firstNewline > -1) cleaned = cleaned.substring(firstNewline + 1);
            if (cleaned.endsWith("```")) cleaned = cleaned.substring(0, cleaned.length() - 3);
        }
        int startBracket = cleaned.indexOf('[');
        int endBracket = cleaned.lastIndexOf(']');

        if (startBracket != -1 && endBracket != -1 && startBracket < endBracket) {
            return cleaned.substring(startBracket, endBracket + 1);
        }
        return cleaned.trim();
    }
}