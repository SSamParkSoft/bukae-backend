package com.java.bukae.gemini.service;

import com.fasterxml.jackson.core.JsonProcessingException;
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
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <h2>Google Gemini API 연동 클라이언트</h2>
 * <p>
 * Google의 Generative AI (Gemini Pro/Flash) 모델과 HTTP 통신을 수행하여
 * 텍스트 생성(Text Generation) 및 멀티모달 이미지 분석(Vision) 기능을 제공합니다.
 * </p>
 *
 * <h3>🛠 아키텍처 및 설계 의도</h3>
 * <ul>
 * <li><b>Stateless:</b> 본 서비스는 상태를 저장하지 않으며, 모든 요청은 독립적인 트랜잭션으로 처리됩니다.</li>
 * <li><b>Fail-Fast:</b> 외부 API 장애 시 {@link BusinessException}을 즉시 발생시켜 상위 레이어에서 핸들링하도록 설계되었습니다.</li>
 * <li><b>Safety First:</b> 구글의 AI 유해성 필터 정책을 준수하며, {@code BLOCK_ONLY_HIGH} 설정을 통해 과도한 필터링으로 인한 서비스 거부를 방지합니다.</li>
 * </ul>
 *
 * <h3>⚠️ 운영 및 유지보수 가이드</h3>
 * <ul>
 * <li><b>Quota & Rate Limit:</b> 429 에러(Too Many Requests) 발생 시, 재시도(Retry) 로직이나 지수 백오프(Exponential Backoff) 적용이 필요할 수 있습니다.</li>
 * <li><b>Latency:</b> 이미지 분석 요청은 평균 3~5초, 긴 텍스트 생성은 최대 10초까지 소요될 수 있습니다.
 * Client(Front-end) 및 Web Server(Nginx 등)의 Timeout 설정을 확인하십시오.</li>
 * <li><b>Data Privacy:</b> 로깅 시 {@code apiKey}나 민감한 프롬프트 내용이 노출되지 않도록 Log Level 관리가 필요합니다.</li>
 * </ul>
 *
 * @author Java-Expert-Agent
 * @version 1.1.0
 * @see <a href="https://ai.google.dev/docs">Gemini API Documentation</a>
 */
@Slf4j
@Service
public class GeminiClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;

    private static final String GOOGLE_API_HEADER = "x-goog-api-key";

    /**
     * LLM 응답에서 순수 JSON 배열([])만 추출하기 위한 정규식.
     * <p>
     * Gemini가 가끔 "Here is the JSON:" 같은 사족(chatty response)이나
     * 마크다운 코드 블록(```json ... ```)을 포함하여 응답하는 경우가 있어,
     * 이를 제거하고 순수 데이터만 파싱하기 위해 사용합니다. (Non-greedy 매칭 적용)
     * </p>
     */
    private static final Pattern JSON_ARRAY_PATTERN = Pattern.compile("\\[.*?]", Pattern.DOTALL);

    /**
     * [Safety Settings] 유해 콘텐츠 차단 수준 설정.
     * <p>
     * <b>BLOCK_ONLY_HIGH:</b> 높은 확률로 유해하다고 판단되는 경우만 차단합니다.
     * 쇼츠 대본 특성상 약간의 자극적인 표현(어그로)이 포함될 수 있으므로,
     * 필터링 강도를 낮추어 정상적인 콘텐츠 생성 실패율을 최소화합니다.
     * </p>
     */
    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH")
    );

    public GeminiClient(RestTemplate restTemplate,
                        ObjectMapper objectMapper,
                        @Value("${gemini.api.key}") String apiKey,
                        @Value("${gemini.model.id:gemini-2.0-flash}") String modelId) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
    }

    /**
     * 현재 설정된 모델 ID에 기반한 API 엔드포인트를 반환합니다.
     * <p>모델 변경(예: pro -> flash) 시 application.yml만 수정하면 반영됩니다.</p>
     */
    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    /**
     * 씬(Scene)별 대본 DTO.
     * <p>내부 클래스로 선언하여 외부 의존성을 줄이고 응집도를 높였습니다.</p>
     */
    @Data
    public static class SceneScript {
        private int scene;
        private String script;
    }

    /**
     * <h2>[기능 1] 쇼츠 대본 생성 (Text Generation)</h2>
     * <p>
     * 상품 정보와 Vision API로 분석된 이미지 정보를 결합하여, JSON 포맷의 구조화된 대본을 생성합니다.
     * </p>
     *
     * <h3>프로세스:</h3>
     * <ol>
     * <li>Prompt Engineering: 상품 설명 + 스타일 + 이미지 분석 결과를 하나의 컨텍스트로 병합합니다.</li>
     * <li>Request: JSON 모드를 강제하여 응답의 파싱 안정성을 확보합니다.</li>
     * <li>Parsing: 응답에서 JSON 배열을 추출하고, 요청한 씬 개수(List Size)와 일치하도록 보정합니다.</li>
     * </ol>
     *
     * @param productDescription 사용자가 입력한 상품명 및 상세 설명
     * @param imageAnalyses      Vision API를 통해 사전 분석된 이미지 묘사 텍스트 리스트
     * @param scriptType         대본 스타일 (감성형, 정보형, 리뷰형 등 전략 패턴 적용 가능)
     * @return 씬 순서대로 정렬된 대본 텍스트 리스트 (실패 시 빈 문자열로 채워짐)
     * @throws BusinessException JSON 파싱 실패 또는 API 연동 오류 발생 시
     */
    public List<String> generateScript(String productDescription, List<String> imageAnalyses, ShortsScriptType scriptType) {
        log.info("📝 대본 생성 요청 - 상품: [{}], 씬 개수: [{}]", productDescription, imageAnalyses.size());

        // 1. 프롬프트 구성 (Text Block 활용으로 가독성 및 유지보수 용이성 확보)
        // Prompt Engineering: Role 부여 + Context 제공 + Constraints 명시
        String imageAnalysisText = buildImageAnalysisText(imageAnalyses);
        String prompt = """
                당신은 유튜브 쇼츠(Shorts) 광고 대본을 작성하는 전문 카피라이터입니다.
                주어진 상품 설명과 이미지 분석 결과를 바탕으로, 시청자의 구매 욕구를 자극하는 대본을 작성하세요.
                
                ### 1. 상품 정보
                %s
                
                ### 2. 스타일 가이드
                - 컨셉: %s
                - 지침: %s
                - 오프닝: "%s" 느낌으로 강렬하게 시작.
                - 길이: 각 씬당 1~2문장으로 짧고 임팩트 있게.
                
                ### 3. 장면별 이미지 분석 (시각적 맥락)
                %s
                
                ### 4. 출력 형식 (Strict JSON)
                반드시 아래 JSON 배열 포맷으로만 응답하세요. 마크다운(```json)이나 부가 설명은 절대 포함하지 마세요.
                [
                  { "scene": 1, "script": "대본 내용..." },
                  { "scene": 2, "script": "대본 내용..." }
                ]
                """.formatted(
                productDescription,
                scriptType.getTitle(),
                scriptType.getPromptInstruction(),
                scriptType.getOpeningPhrase(),
                imageAnalysisText
        );

        // 2. 요청 객체 생성 (JSON 모드 활성화로 환각(Hallucination) 및 포맷 오류 최소화)
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt)))
                .generationConfig(new GeminiRequest.GenerationConfig("application/json"))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        // 3. API 호출
        GeminiResponse response = sendGeminiRequest(requestBody);
        String jsonText = extractText(response);

        // 4. 파싱 및 결과 보정 (UI 렌더링 에러 방지를 위한 방어 로직 포함)
        return parseScriptResponse(jsonText, imageAnalyses.size());
    }

    /**
     * <h2>[기능 2] 이미지 분석 (Multimodal Vision)</h2>
     * <p>
     * 외부 이미지 URL을 다운로드하여 Base64로 인코딩한 후, Gemini 에게 이미지 묘사를 요청합니다.
     * </p>
     *
     * @param imageUrl           분석할 이미지의 원격 URL
     * @param productDescription 상품 설명 (이미지 분석의 정확도를 높이기 위한 힌트로 제공)
     * @return 이미지를 묘사한 텍스트 (2문장 내외)
     * @throws BusinessException 이미지 다운로드 실패(404), 용량 초과(10MB), 또는 API 오류 시
     */
    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ 이미지 분석 요청: URL=[{}]", imageUrl);

        // 1. 이미지 다운로드 및 유효성 검증 (용량, MIME Type)
        ImagePayload imagePayload = downloadImage(imageUrl);

        // 2. Vision 프롬프트 구성
        // 상품 정보를 힌트로 주어 엉뚱한 사물로 인식하는 것을 방지합니다.
        String prompt = String.format(
                "이 이미지는 '%s' 상품의 사진입니다. " +
                        "쇼츠 영상의 배경으로 쓰일 때, 이 장면에서 시각적으로 강조해야 할 특징, 분위기, 주요 피사체를 2문장 내외로 묘사해주세요.",
                productDescription
        );

        // 3. 요청 생성 (Text + Image 멀티모달 요청)
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(
                        GeminiRequest.Content.builder()
                                .parts(List.of(
                                        GeminiRequest.Part.fromText(prompt),
                                        GeminiRequest.Part.fromImage(imagePayload.mimeType(), imagePayload.base64Data())
                                ))
                                .build()
                ))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        // 4. API 호출 및 텍스트 추출
        GeminiResponse response = sendGeminiRequest(requestBody);
        return extractText(response);
    }

    /**
     * <h2>[기능 3] 영상 제목 생성 (Creative Text)</h2>
     * <p>클릭률(CTR)을 높이기 위한 자극적이고 트렌디한 제목을 생성합니다.</p>
     * * @param productDescription 상품 정보
     * @param fullScript         생성된 전체 대본 (대본의 맥락을 반영한 제목 생성)
     * @return 이모지가 포함된 20자 이내의 제목 문자열
     */
    public String generateVideoTitle(String productDescription, String fullScript) {
        String prompt = """
                당신은 유튜브 썸네일/제목 전문 '어그로 장인'입니다.
                아래 정보를 바탕으로 클릭률(CTR)을 극대화할 수 있는 제목 1개를 작성하세요.
                
                ### 가이드
                - 20자 이내, 강렬하고 짧게.
                - 호기심 자극, 이득(Benefit) 강조.
                - 이모지(🔥, ✨, 😲) 1개 필수 포함.
                - 따옴표나 설명 없이 **제목 텍스트만** 출력.
                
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
    // Private Helper Methods (Internal Logic)
    // ========================================================================

    /**
     * <h2>Gemini API 실제 통신 및 예외 처리</h2>
     * <p>
     * 네트워크 오류, 타임아웃, API 제한(429), 유해성 필터링 등을 구분하여 처리합니다.
     * </p>
     */
    private GeminiResponse sendGeminiRequest(GeminiRequest requestBody) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(GOOGLE_API_HEADER, apiKey);

        HttpEntity<GeminiRequest> httpEntity = new HttpEntity<>(requestBody, headers);
        long startTime = System.currentTimeMillis();

        try {
            log.debug("📡 [Gemini API 요청] 모델: {}", modelId);

            ResponseEntity<GeminiResponse> responseEntity = restTemplate.exchange(
                    getApiUrl(), HttpMethod.POST, httpEntity, GeminiResponse.class
            );

            GeminiResponse response = responseEntity.getBody();

            // 1. 성공 응답 내 데이터 존재 여부 검증
            if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
                log.error("❌ [Gemini API] 응답 데이터가 비어 있음 (Safety Filter 차단 가능성)");
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            log.debug("✅ [Gemini API] 통신 성공 - 소요시간: {}ms", System.currentTimeMillis() - startTime);
            return response;

        } catch (HttpStatusCodeException e) {
            // 2. HTTP 상태 코드 에러 (4xx, 5xx)
            log.error("❌ [Gemini API] HTTP 오류 발생 - 상태코드: {}, 응답내용: {}", e.getStatusCode(), e.getResponseBodyAsString());

            if (e.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
                // Rate Limit 초과 시 (실무에서는 여기서 Retry 전략을 고민해야 함)
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "AI 호출 한도를 초과했습니다.");
            }
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);

        } catch (ResourceAccessException e) {
            // 3. 타임아웃 또는 네트워크 연결 실패
            log.error("❌ [Gemini API] 네트워크/타임아웃 오류 - 사유: {}", e.getMessage());

            if (e.getCause() instanceof SocketTimeoutException) {
                throw new BusinessException(ErrorCode.AI_TIMEOUT);
            }
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "AI 서버와 연결할 수 없습니다.");

        } catch (Exception e) {
            // 4. 기타 예상치 못한 오류
            log.error("❌ [Gemini API] 알 수 없는 오류 - 타입: {}, 메시지: {}", e.getClass().getSimpleName(), e.getMessage());
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        }
    }

    private GeminiRequest.Content createContent(String text) {
        return GeminiRequest.Content.builder()
                .parts(List.of(GeminiRequest.Part.fromText(text)))
                .build();
    }

    /**
     * 복잡한 Gemini 응답 객체 구조에서 실제 텍스트 내용만 안전하게 추출합니다.
     */
    private String extractText(GeminiResponse response) {
        try {
            return response.getCandidates().get(0).getContent().getParts().get(0).getText();
        } catch (NullPointerException | IndexOutOfBoundsException e) {
            log.error("❌ Gemini 응답 파싱 실패: 예상치 못한 응답 구조. Response: {}", response);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "AI 응답 형식이 올바르지 않습니다.");
        }
    }

    private String buildImageAnalysisText(List<String> analyses) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < analyses.size(); i++) {
            sb.append(String.format("- Scene %d: %s\n", i + 1, analyses.get(i)));
        }
        return sb.toString();
    }

    /**
     * LLM이 생성한 JSON 문자열을 파싱하여 Java 리스트로 변환합니다.
     * <p>
     * LLM은 요청한 개수보다 적게 생성하거나 형식을 틀릴 수 있으므로,
     * 요청한 씬 개수({@code requiredSize})만큼 빈 데이터를 채워주는 Fallback 로직이 포함되어 있습니다.
     * </p>
     */
    private List<String> parseScriptResponse(String jsonText, int requiredSize) {
        try {
            // Regex를 사용해 Markdown Backticks 등을 제거하고 순수 JSON 배열만 추출
            String cleanedJson = extractJsonArray(jsonText);
            List<SceneScript> sceneScripts = objectMapper.readValue(cleanedJson, new TypeReference<>() {});

            List<String> finalScripts = new ArrayList<>();
            for (SceneScript item : sceneScripts) {
                finalScripts.add(item.getScript());
            }

            // [Defensive Programming] 요청한 이미지 개수보다 대본이 적게 생성된 경우, UI 인덱스 오류 방지를 위해 빈 값 채움
            while (finalScripts.size() < requiredSize) {
                log.warn("⚠️ 생성된 대본 개수가 부족하여 빈 값으로 채웁니다. (요청: {}, 생성: {})", requiredSize, finalScripts.size());
                finalScripts.add("");
            }
            return finalScripts;
        } catch (JsonProcessingException e) {
            log.error("❌ JSON 파싱 실패. 원본 텍스트: {}", jsonText, e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "대본 생성 결과를 처리하는 중 오류가 발생했습니다.");
        }
    }

    private String extractJsonArray(String text) {
        Matcher matcher = JSON_ARRAY_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group();
        }
        // 매칭되는 패턴이 없으면 원본 텍스트가 순수 JSON일 수 있으므로 그대로 반환
        return text.trim();
    }

    /**
     * 이미지 데이터 처리를 위한 불변 객체 (Java 16+ Record).
     * <p>Lombok @Data 대신 Record를 사용하여 불변성 보장 및 보일러플레이트 코드 제거.</p>
     */
    private record ImagePayload(String mimeType, String base64Data) {}

    /**
     * UR 로부터 이미지를 다운로드하고 유효성을 검사합니다.
     * @param imageUrl 다운로드할 이미지 URL
     * @return MIME 타입과 Base64 인코딩된 문자열을 포함한 Payload
     * @throws BusinessException URL이 비어있거나, 다운로드 실패, 또는 용량 제한(10MB) 초과 시
     */
    @SuppressWarnings("HttpUrlsUsage")
    private ImagePayload downloadImage(String imageUrl) {
        if (!StringUtils.hasText(imageUrl)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미지 URL이 비어있습니다.");
        }
        // [보안 추가] SSRF 방어: 허용되지 않은 프로토콜 및 도메인 체크
        if (!imageUrl.startsWith("http://") && !imageUrl.startsWith("https://")) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "허용되지 않은 프로토콜입니다.");
        }
        // TODO: 프로덕션 환경에서는 도메인 화이트리스트 검증 로직 추가 권장

        try {
            ResponseEntity<byte[]> response = restTemplate.getForEntity(imageUrl, byte[].class);
            byte[] bytes = response.getBody();

            if (bytes == null || bytes.length == 0) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "이미지 데이터를 불러올 수 없습니다 (Empty Response).");
            }

            // [Resource Limit] Gemini API는 단일 이미지 20MB 제한이 있으나, 네트워크 부하를 고려하여 10MB로 제한
            if (bytes.length > 10 * 1024 * 1024) {
                log.warn("⚠️ 이미지 용량 초과: {} bytes, Url: {}", bytes.length, imageUrl);
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미지 크기는 10MB를 초과할 수 없습니다.");
            }

            // Content-Type 헤더가 없는 경우 확장자를 통해 추론하는 Fallback 로직
            MediaType contentType = response.getHeaders().getContentType();
            String mimeType = (contentType != null) ? contentType.toString() : guessMimeTypeFromExtension(imageUrl);

            String base64Data = Base64.getEncoder().encodeToString(bytes);
            return new ImagePayload(mimeType, base64Data);

        } catch (RestClientException e) {
            log.warn("❌ 이미지 다운로드 실패: URL=[{}], Error=[{}]", imageUrl, e.getMessage());
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "이미지 다운로드에 실패했습니다. URL을 확인해주세요.");
        }
    }
    /**
     * LLM 응답에서 순수 JSON 객체({})만 추출하기 위한 정규식.
     */
    private static final Pattern JSON_OBJECT_PATTERN = Pattern.compile("\\{.*}", Pattern.DOTALL);

    /**
     * <h2>쇼핑 검색 정보 추출 (Korean Search Optimized & Pagination)</h2>
     * <p>
     * 사용자의 자연어에서 불필요한 수식어를 제거한 '단일 핵심 한글 명사'와
     * 결과 개수 제한(pageSize)을 포함한 검색 의도를 추출합니다.
     * </p>
     */
    public SearchIntent analyzeShoppingQuery(String userQuery) {
        log.info("🔍 검색 의도 및 결과 제한 분석 시작: [{}]", userQuery);

        // 1. 프롬프트 구성: 단일 명사 추출 + 결과 개수 파악 지침 추가
        String prompt = """
        당신은 쇼핑 검색 전문가입니다. 사용자의 요청에서 검색 효율이 가장 높은 명사 위주의 한글 키워드와
        필요한 결과 개수를 JSON 으로 추출하세요.
        
        ### 지침:
        1. keywords:
           - '가성비', '좋은', '추천', '저렴한' 같은 주관적인 형용사는 무조건 제거하세요.
           - 상품의 본질을 나타내는 **단일 핵심 명사(또는 복합 명사)** 1개만 리스트에 담으세요.
           - 예: "캠핑가서 쓰기 좋은 릴렉스 체어" -> ["릴렉스 체어"]
        2. category: 상품의 표준 카테고리를 한국어로 추출하세요.
        3. maxPrice: 사용자의 예산을 숫자만 추출하세요. (100만원 -> 1000000). 없으면 null.
        4. pageSize:
           - 사용자가 특정 개수를 언급했다면 그 숫자를 추출하세요 (예: "3개 보여줘" -> 3).
           - "많이", "리스트" 등의 표현이 있으면 50을 추출하세요.
           - 특별한 언급이 없으면 기본값인 20을 추출하세요.
           - 최대치는 50으로 제한합니다.
        
        ### 사용자 요청:
        "%s"
        
        ### 출력 형식 (Strict JSON):
        {
          "keywords": ["한글 핵심 키워드"],
          "category": "카테고리명",
          "maxPrice": 1000000,
          "pageSize": 20
        }
        """.formatted(userQuery);

        // 2. API 요청 (JSON 모드 활용)
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(createContent(prompt)))
                .generationConfig(new GeminiRequest.GenerationConfig("application/json"))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        try {
            GeminiResponse response = sendGeminiRequest(requestBody);
            String jsonText = extractText(response);

            // 3. JSON 파싱 (pageSize 필드가 포함된 SearchIntent DTO 로 매핑)
            SearchIntent intent = parseSearchIntent(jsonText);

            log.info("🧠 AI 분석 완료: 키워드={}, 가격제한={}, 페이지크기={}",
                    intent.keywords(), intent.maxPrice(), intent.pageSize());

            return intent;

        } catch (Exception e) {
            log.error("❌ Gemini 분석 중 오류 발생: {}", e.getMessage());
            // 장애 발생 시 세이프티 폴백: 원문 키워드 + 시스템 기본 pageSize(20)
            return new SearchIntent(List.of(userQuery), null, "ETC", null, 20);
        }
    }

    /**
     * LLM의 JSON 응답을 SearchIntent DTO로 안전하게 변환합니다.
     */
    private SearchIntent parseSearchIntent(String jsonText) {
        try {
            // 마크다운 코드 블록(```json) 등을 제거하고 순수 { } 내용만 추출
            String cleanedJson = extractJsonObject(jsonText);
            return objectMapper.readValue(cleanedJson, SearchIntent.class);
        } catch (JsonProcessingException e) {
            log.error("❌ 쇼핑 의도 JSON 파싱 실패. 원본: {}", jsonText, e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "AI 분석 결과를 처리하는 중 오류가 발생했습니다.");
        }
    }

    private String extractJsonObject(String text) {
        Matcher matcher = JSON_OBJECT_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group();
        }
        return text.trim();
    }

    private String guessMimeTypeFromExtension(String imageUrl) {
        String lower = imageUrl.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/jpeg"; // Default Fallback
    }
}