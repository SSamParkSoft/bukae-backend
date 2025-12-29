package com.java.bukae.gemini.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.gemini.dto.GeminiRequest;
import com.java.bukae.gemini.dto.GeminiResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.studio.entity.ShortsScriptType;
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

    /**
     * [최종형] AI 기반 쇼핑 검색 의도 분석
     * 카테고리 대신 키워드 조합과 가격 필터로 검색 정확도를 극대화합니다.
     */
    public SearchIntent analyzeShoppingQuery(String userQuery) {
        log.info("🔍 [AI 검색 분석] 프로세스 시작 - 입력: [{}]", userQuery);
        long startTime = System.currentTimeMillis();

        String prompt = """
            당신은 '글로벌 이커머스 검색 최적화(SEO) 전문가'입니다.
            사용자의 검색어를 분석하여 AliExpress 에서 본체 상품이 가장 잘 노출될 파라미터를 생성하세요.
            
            ### 지침:
            1. keywords:
               - [영문 보강 키워드 리스트]와 [한글 핵심 명사]를 포함하세요.
               - 본체 상품임을 명시하는 단어들을 조합하세요. (예: "노트북" -> "Laptop", "Computer", "Notebook")
            2. sort:
               - 기본값은 "VOLUME_DESC"(인기순)입니다.
               - 사용자가 '싼 순서', '최저가'를 언급하면 "SALE_PRICE_ASC"를 사용하세요.
            3. minPrice (중요):
               - 해당 상품이 '액세서리(가방, 케이스 등)'일 수 없는 최소 본체 가격을 추정하여 숫자로 넣으세요.
               - 예: 노트북(200000), 이어폰(15000). 특별한 추정이 어려우면 null.
            
            ### 사용자 요청: "%s"
            
            ### 출력 형식 (JSON):
            {
              "keywords": ["English Primary", "English Secondary", "한글 핵심"],
              "sort": "VOLUME_DESC",
              "minPrice": 200000,
              "maxPrice": null,
              "pageSize": 20
            }
            """.formatted(userQuery);

        try {
            String jsonText = callGeminiText(prompt, true, 0.1f, "쇼핑 의도 분석");
            SearchIntent intent = objectMapper.readValue(extractJsonObject(jsonText), SearchIntent.class);

            log.info("✅ [AI 검색 분석] 완료 | 키워드: {} | 소요시간: {}ms",
                    intent.getCombinedKeywords(), (System.currentTimeMillis() - startTime));

            return intent;

        } catch (Exception e) {
            log.error("❌ [AI 검색 분석] 장애 발생 - 폴백 모드 전환: {}", e.getMessage());

            // [수정 포인트] DTO 구조에 맞춰 "ETC"를 제거하고 null/Integer를 배치
            return new SearchIntent(
                    List.of(userQuery), // 원문 그대로 키워드 사용
                    "VOLUME_DESC",      // 기본 인기순
                    null,               // 가격 제한 없음 (안전)
                    null,
                    20                  // 기본 페이지 사이즈
            );
        }
    }

    /**
     * [기능 2] 장면별 분석 데이터를 기반으로 유기적인 통합 대본 생성
     */
    /**
     * [초정밀 고도화] 컨셉별 페르소나와 이미지 시퀀스를 결합한 통합 대본 생성
     */
    public List<String> generateScript(String productDescription, List<String> imageAnalyses, ShortsScriptType scriptType) {
        log.info("📝 [AI 통합 대본 생성] 컨셉: {}, 장면 수: {}건", scriptType.getTitle(), imageAnalyses.size());

        // 1. 장면별 시각 데이터를 타임라인 형태로 가공
        StringBuilder storyboardBuilder = new StringBuilder();
        for (int i = 0; i < imageAnalyses.size(); i++) {
            storyboardBuilder.append(String.format("[장면 %d 화면]: %s\n", i + 1, imageAnalyses.get(i)));
        }

        // 2. 고도화된 프롬프트 구성
        String prompt = """
            당신은 숏폼(Shorts, Reels, TikTok) 시장을 씹어먹는 '천재 카피라이터'이자 '영상 감독'입니다.
            제공된 [장면별 시각 데이터]를 바탕으로, 시청자의 뇌에 박히는 유기적인 슬라이드쇼 대본을 작성하세요.
            
            ### 1. 필독: 스타일 가이드 (Persona)
            - **컨셉**: %s
            - **핵심 지침**: %s
            - **오프닝 강제**: 영상의 첫 문장은 반드시 "%s" 느낌으로 시작하거나 이 문구를 적절히 변형하여 강력하게 후킹하세요.
            
            ### 2. 작성 원칙 (Strict Rules)
            - **장면 연결성(Flow)**: 슬라이드가 넘어갈 때 말이 툭툭 끊기지 않도록 "그런데 말이죠", "자, 이제", "사실 이건" 등 컨셉에 맞는 전환어를 사용하여 장면 간의 이음새를 매끄럽게 만드세요.
            - **시각적 동기화(Sync)**: 각 나레이션은 반드시 해당 [장면 화면]에 묘사된 내용과 직접적으로 연관되어야 합니다. (화면에 없는 허구의 묘사 금지)
            - **길이 제어**: 장면당 1~2문장 이내로 짧고 강렬하게 작성하세요.
            - **금지 사항**: 이모지 절대 사용 금지, 마크다운 기법(**, # 등) 사용 금지.
            
            ### 3. 입력 데이터
            - **상품 정보**: %s
            - **장면별 시각 데이터 (타임라인)**:
            %s
            
            ### 4. 출력 형식 (Strict JSON Array)
            반드시 아래 JSON 포맷으로만 응답하세요.
            [
              { "scene": 1, "script": "오프닝 후킹 멘트" },
              { "scene": 2, "script": "연결되는 상세 설명" }
            ]
            """.formatted(
                scriptType.getTitle(),
                scriptType.getPromptInstruction(), // 말투, 텐션, 반말/존댓말 지침 적용
                scriptType.getOpeningPhrase(),      // 고정 오프닝 멘트 주입
                productDescription,
                storyboardBuilder.toString()
        );

        // 컨셉의 일관성을 극대화하기 위해 temperature를 0.3으로 낮춰 설정 (정체성 유지)
        String jsonResponse = callGeminiText(prompt, true, 0.3f, "컨셉별 통합 대본 생성");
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

    /**
     * [기능 2] 영상 상세 설명 생성: 마크다운 배제 및 가독성 최적화 버전
     */
    public String generateVideoDescription(String productDescription, String fullScript) {
        log.info("📝 [AI 상세설명 생성] 마크다운 배제 모드로 프로세스 시작");

        String prompt = """
            당신은 SNS 마케팅 전문가입니다. 영상의 노출 알고리즘을 최적화하고 구매를 유도하는 상세 설명을 작성하세요.
            
            ### 작성 규칙 (필독):
            1. **절대 마크다운(Markdown) 기법을 사용하지 마세요.** (예: **, ##, __ 등 사용 금지)
            2. 강조하고 싶은 부분은 마크다운 대신 적절한 이모지(✅, 🚀, ✨ 등)를 사용하세요.
            3. 문단 사이에는 반드시 빈 줄을 두어 모바일 가독성을 극대화하세요.
            4. 첫 줄은 시선을 끄는 후킹 문구로 시작하고, 하단에는 강력한 행동 유도(CTA)를 포함하세요.
            
            ### 구성 요소:
            - 첫 줄: 영상 내용을 요약하는 강력한 한 줄.
            - 본문: 상품의 핵심 장점들을 개행을 활용하여 나열.
            - 하단: "프로필 링크 확인" 등 행동 유도.
            
            ### 데이터:
            - 상품 정보: %s
            - 대본 내용: %s
            
            ### 출력 형식:
            사설 없이 개행과 텍스트, 이모지만으로 구성된 본문만 출력하세요.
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
            String json = extractJsonArray(jsonText);
            JsonNode node = objectMapper.readTree(json);

            List<String> result = new ArrayList<>();

            if (node.isArray()) {
                // ✅ case 1: ["대본1", "대본2"]
                if (!node.isEmpty() && node.get(0).isTextual()) {
                    for (JsonNode n : node) {
                        result.add(n.asText());
                    }
                }
                // ✅ case 2: [{ "script": "..." }]
                else if (!node.isEmpty() && node.get(0).has("script")) {
                    for (JsonNode n : node) {
                        JsonNode s = n.get("script");

                        if (s.isTextual()) {
                            result.add(s.asText());
                        } else if (s.isArray()) {
                            // 💡 Gemini가 script를 배열로 준 경우
                            List<String> lines = objectMapper.convertValue(
                                    s, new TypeReference<>() {
                                    });
                            result.add(String.join(" ", lines));
                        }
                    }
                }
            }

            // 🔥 길이 보정 (이미지 수만큼)
            while (result.size() < requiredSize) {
                result.add("");
            }

            return result;

        } catch (Exception e) {
            log.error("❌ [AI 대본 파싱] 실패 - 원문 응답:\n{}", jsonText, e);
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
}