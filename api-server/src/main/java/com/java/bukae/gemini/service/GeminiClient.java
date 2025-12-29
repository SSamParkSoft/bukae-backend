package com.java.bukae.gemini.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.gemini.dto.GeminiRequest;
import com.java.bukae.gemini.dto.GeminiResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.studio.entity.ShortsScriptType;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <h2>Google Gemini API 통합 클라이언트 (v1.3.0)</h2>
 * <p>
 * 본 서비스는 AI를 활용한 쇼핑 의도 분석 및 영상 콘텐츠 메타데이터 생성을 담당합니다.
 * 모든 프롬프트는 페르소나 주입(Persona Injection) 기법을 사용하여 출력 품질을 극대화했습니다.
 * </p>
 */
@Slf4j
@Service
public class GeminiClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;

    private static final String GOOGLE_API_HEADER = "x-goog-api-key";
    private static final Pattern JSON_ARRAY_PATTERN = Pattern.compile("\\[.*?]", Pattern.DOTALL);
    private static final Pattern JSON_OBJECT_PATTERN = Pattern.compile("\\{.*}", Pattern.DOTALL);

    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH")
    );

    public GeminiClient(RestTemplate restTemplate, ObjectMapper objectMapper,
                        @Value("${gemini.api.key}") String apiKey,
                        @Value("${gemini.model.id}") String modelId) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    // ========================================================================
    // 🔍 [기능 1] 쇼핑 검색 의도 분석 (글로벌 이커머스 최적화)
    // ========================================================================
    public SearchIntent analyzeShoppingQuery(String userQuery) {
        log.info("🔍 [AI 검색 분석] 사용자 쿼리 분석 시작: [{}]", userQuery);

        String prompt = """
        당신은 글로벌 이커머스 데이터 분석가입니다. 사용자의 검색 의도를 분석하여 AliExpress API 호출에 최적화된 데이터를 추출하세요.
        
        ### 분석 가이드라인:
        - keywords: 인덱싱 성능을 위해 [영문 핵심 명사, 한글 핵심 명사] 형태로 구성하세요.
        - category: 상품과 가장 밀접한 한글 표준 카테고리명을 지정하세요.
        - maxPrice: 예산 언급이 있다면 숫자만 추출하고, 없다면 null을 반환하세요.
        
        ### 사용자 요청:
        "%s"
        
        ### 출력 형식 (반드시 JSON 객체 하나만 반환):
        {
          "keywords": ["English Keyword", "한글 키워드"],
          "category": "카테고리명",
          "maxPrice": 10000,
          "pageSize": 20
        }
        """.formatted(userQuery);

        try {
            String jsonText = callGeminiText(prompt, true, 0.1f, "쇼핑 의도 분석");
            return objectMapper.readValue(extractJsonObject(jsonText), SearchIntent.class);
        } catch (Exception e) {
            log.error("❌ [AI 검색 분석] 장애 발생 - 원문 유지 폴백 실행: {}", e.getMessage());
            return new SearchIntent(List.of(userQuery, userQuery), null, "ETC", null, 20);
        }
    }

    // ========================================================================
    // 🎬 [기능 2] 영상 대본 및 메타데이터 생성 (바이럴 마케팅 고도화)
    // ========================================================================

    public List<String> generateScript(String productDescription, List<String> imageAnalyses, ShortsScriptType scriptType) {
        log.info("📝 [AI 대본 생성] 프로세스 시작 - 상품: {}", productDescription);

        String prompt = """
                당신은 유튜브 쇼츠 전문 작가입니다. 시각적 맥락과 상품 정보를 결합하여 몰입감 있는 대본을 작성하세요.
                
                ### 제약 사항:
                1. 오프닝은 3초 안에 시청자를 사로잡는 강력한 훅(Hook)을 사용하세요.
                2. 각 씬은 이미 분석된 이미지 내용과 자연스럽게 연결되어야 합니다.
                3. 반드시 지정된 JSON 배열 포맷으로만 응답하세요.
                
                ### 데이터:
                - 상품 정보: %s
                - 컨셉: %s
                - 이미지 분석: %s
                """.formatted(productDescription, scriptType.getTitle(), buildImageAnalysisText(imageAnalyses));

        String jsonResponse = callGeminiText(prompt, true, 0.3f, "영상 대본 생성");
        return parseScriptResponse(jsonResponse, imageAnalyses.size());
    }

    public String generateVideoTitle(String productDescription, String fullScript) {
        String prompt = """
                당신은 100만 유튜버의 썸네일 전략가입니다. 클릭률(CTR)을 폭발시킬 수 있는 제목을 작성하세요.
                - 목표: 호기심 유도, 이득 강조, 짧고 강렬함.
                - 규칙: 20자 이내, 이모지 1개 포함, 제목 텍스트만 출력.
                - 컨텍스트: 상품[%s], 대본[%s]
                """.formatted(productDescription, fullScript);

        return callGeminiText(prompt, false, 0.8f, "영상 제목 생성");
    }

    public String generateVideoDescription(String productDescription, String fullScript) {
        String prompt = """
                당신은 SNS 마케팅 전문가입니다. 검색 노출을 최적화하고 구매 전환을 만드는 상세 설명을 작성하세요.
                - 구조: 핵심 요약 후킹 문구 -> 상품 장점(불렛포인트) -> 강력한 행동 유도(CTA).
                - 규칙: 가독성을 위해 줄바꿈을 활용하되, 본문 내용만 깔끔하게 출력.
                - 컨텍스트: 상품[%s], 대본[%s]
                """.formatted(productDescription, fullScript);

        return callGeminiText(prompt, false, 0.7f, "상세 설명 생성");
    }

    public String generateVideoHashtags(String productDescription, String fullScript) {
        String prompt = """
                당신은 소셜 미디어 알고리즘 전문가입니다. 노출 범위를 극대화할 해시태그 10-12개를 추출하세요.
                - 전략: 메가 키워드 30%%, 타겟 키워드 50%%, 바이럴 키워드 20%% 조합.
                - 규칙: '#' 포함, 공백 구분, 사설 없이 해시태그 리스트만 출력.
                - 데이터: %s / %s
                """.formatted(productDescription, fullScript);

        return callGeminiText(prompt, false, 0.6f, "해시태그 생성");
    }

    // ========================================================================
    // 🖼️ [기능 3] 이미지 분석 (멀티모달 비전)
    // ========================================================================
    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ [AI 이미지 분석] 이미지 분석 시도 - URL: {}", imageUrl);
        ImagePayload payload = downloadImage(imageUrl);

        String prompt = String.format(
                "이 사진은 '%s' 상품의 장면입니다. 영상 대본에 활용할 수 있도록 시각적 특징과 분위기를 2문장 내외로 묘사하세요.",
                productDescription
        );

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt), GeminiRequest.Part.fromImage(payload.mimeType(), payload.base64Data())))
                        .build()))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        return extractText(sendGeminiRequest(requestBody, "이미지 분석"));
    }

    // ========================================================================
    // 🛠️ [Internal Helpers] 공통 통신 및 가공 로직
    // ========================================================================

    private String callGeminiText(String prompt, boolean isJsonResponse, float temperature, String taskName) {
        GeminiRequest.GenerationConfig config = GeminiRequest.GenerationConfig.builder()
                .temperature(temperature)
                .maxOutputTokens(2048)
                .responseMimeType(isJsonResponse ? "application/json" : null)
                .build();

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt)))
                .generationConfig(config)
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        return extractText(sendGeminiRequest(requestBody, taskName)).trim();
    }

    private GeminiResponse sendGeminiRequest(GeminiRequest requestBody, String taskName) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(GOOGLE_API_HEADER, apiKey);

        long startTime = System.currentTimeMillis();
        try {
            ResponseEntity<GeminiResponse> response = restTemplate.exchange(
                    getApiUrl(), HttpMethod.POST, new HttpEntity<>(requestBody, headers), GeminiResponse.class);

            if (response.getBody() == null || response.getBody().getCandidates().isEmpty()) {
                log.error("❌ [AI {}] 응답 결과가 비어 있음 (Safety Filter 차단 가능성)", taskName);
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            log.info("✅ [AI {}] 요청 성공 - 소요시간: {}ms", taskName, System.currentTimeMillis() - startTime);
            return response.getBody();
        } catch (HttpStatusCodeException e) {
            log.error("❌ [AI {}] HTTP 오류 발생 - 상태코드: {}, 응답내용: {}", taskName, e.getStatusCode(), e.getResponseBodyAsString());
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        } catch (Exception e) {
            log.error("❌ [AI {}] 통신 장애 발생 - 메시지: {}", taskName, e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private String extractText(GeminiResponse response) {
        return response.getCandidates().get(0).getContent().getParts().get(0).getText();
    }

    private String extractJsonObject(String text) {
        Matcher matcher = JSON_OBJECT_PATTERN.matcher(text);
        return matcher.find() ? matcher.group() : text.trim();
    }

    private String extractJsonArray(String text) {
        Matcher matcher = JSON_ARRAY_PATTERN.matcher(text);
        return matcher.find() ? matcher.group() : text.trim();
    }

    private GeminiRequest.Content createContent(String text) {
        return GeminiRequest.Content.builder().parts(List.of(GeminiRequest.Part.fromText(text))).build();
    }

    private String buildImageAnalysisText(List<String> analyses) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < analyses.size(); i++) {
            sb.append("- 장면 ").append(i + 1).append(": ").append(analyses.get(i)).append("\n");
        }
        return sb.toString();
    }

    private List<String> parseScriptResponse(String jsonText, int requiredSize) {
        try {
            List<SceneScript> scripts = objectMapper.readValue(extractJsonArray(jsonText), new TypeReference<>() {});
            List<String> result = new ArrayList<>();
            for (SceneScript s : scripts) result.add(s.getScript());
            while (result.size() < requiredSize) result.add("");
            return result;
        } catch (Exception e) {
            log.error("❌ [AI 대본 파싱] JSON 구조 해석 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private ImagePayload downloadImage(String imageUrl) {
        try {
            ResponseEntity<byte[]> res = restTemplate.getForEntity(imageUrl, byte[].class);

            // 1. 응답 바디(Body) 널 체크
            byte[] bytes = res.getBody();
            if (bytes == null || bytes.length == 0) {
                log.error("❌ [이미지 다운로드] 실패 - 응답 바디가 비어 있음: {}", imageUrl);
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
            }

            // 2. Content-Type 추출 및 NPE 방지 전략
            String mimeType = Optional.ofNullable(res.getHeaders().getContentType())
                    .map(MediaType::toString)
                    .orElseGet(() -> guessMimeTypeFromExtension(imageUrl));

            log.info("📥 [이미지 다운로드] 성공 - MIME: {}, 크기: {} bytes", mimeType, bytes.length);

            return new ImagePayload(mimeType, Base64.getEncoder().encodeToString(bytes));

        } catch (Exception e) {
            log.error("❌ [이미지 다운로드] 장애 발생 - URL: {}, 사유: {}", imageUrl, e.getMessage());
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    /**
     * URL 확장자를 통해 MIME 타입을 추론하는 폴백(Fallback) 메서드
     */
    private String guessMimeTypeFromExtension(String imageUrl) {
        String lowerUrl = imageUrl.toLowerCase();
        if (lowerUrl.endsWith(".png")) return "image/png";
        if (lowerUrl.endsWith(".webp")) return "image/webp";
        if (lowerUrl.endsWith(".gif")) return "image/gif";
        return "image/jpeg"; // 가장 일반적인 기본값
    }

    private record ImagePayload(String mimeType, String base64Data) {}
    @Data public static class SceneScript { private int scene; private String script; }
}