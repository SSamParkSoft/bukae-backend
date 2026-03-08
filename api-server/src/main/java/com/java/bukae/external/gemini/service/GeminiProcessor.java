package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.gemini.dto.GeminiEmbeddingRequest;
import com.java.bukae.external.gemini.dto.GeminiEmbeddingResponse;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.common.constants.MdcConstants;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <h2>Gemini API 실행 엔진 (Processor)</h2>
 * <p>
 * 비즈니스 로직(Client)과 저수준 통신 로직(Processor)을 분리(Separation of Concerns)하기 위한
 * 컴포넌트입니다.
 * HTTP 통신, 이미지 다운로드, JSON 파싱 등 인프라 레벨의 작업을 전담합니다.
 * </p>
 * <p>
 * <b>타임아웃 전략:</b><br>
 * "geminiRestTemplate" (15초)을 주입받아 AI 모델의 긴 응답 시간을 안전하게 처리합니다.
 * </p>
 */
@Slf4j
@Component
public class GeminiProcessor {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    private static final Pattern JSON_ARRAY_PATTERN = Pattern.compile("\\[.*?]", Pattern.DOTALL);
    private static final Pattern JSON_OBJECT_PATTERN = Pattern.compile("\\{.*}", Pattern.DOTALL);

    /**
     * GeminiProcessor 생성자.
     *
     * @param restTemplate "geminiRestTemplate" 빈이 주입되어야 합니다.
     * @param objectMapper JSON 처리기
     */
    public GeminiProcessor(@Qualifier("geminiRestTemplate") RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Gemini 모델에 요청을 전송하고 응답을 수신합니다.
     * <p>
     * HTTP 상태 코드 오류나 응답 본문 누락 등 다양한 실패 케이스를 처리하여,
     * 상위 레이어에서 일관된 {@link BusinessException}으로 다룰 수 있게 합니다.
     * </p>
     *
     * @param requestBody Google API 요청 페이로드
     * @param apiKey      Google API 인증 키
     * @param url         API 엔드포인트 URL
     * @param taskName    로깅용 작업 명칭 (예: "이미지 분석")
     * @return GeminiResponse 성공적인 응답 객체
     * @throws BusinessException AI 응답이 없거나 통신에 실패한 경우
     */
    @CircuitBreaker(name = "gemini")
    @Retry(name = "gemini")
    public GeminiResponse sendRequest(GeminiRequest requestBody, String apiKey, String url, String taskName) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        // [Observability] 분산 추적을 위한 TraceID 주입 (사용자 요청 -> API 서버 -> Gemini)
        String traceId = MDC.get(MdcConstants.TRACE_ID);
        if (traceId != null) {
            headers.add("X-Request-ID", traceId);
        }

        // [Fix] API Key는 헤더("x-goog-api-key")보다 쿼리 파라미터("?key=") 방식이 더 호환성이 높음
        // "API keys are not supported by this API" 오류 해결을 위해 방식 변경
        String finalUrl = url + "?key=" + apiKey;

        long startTime = System.currentTimeMillis();
        try {
            ResponseEntity<GeminiResponse> response = restTemplate.exchange(
                    Objects.requireNonNull(finalUrl), Objects.requireNonNull(HttpMethod.POST),
                    new HttpEntity<>(requestBody, headers), GeminiResponse.class);

            GeminiResponse body = response.getBody();
            if (body == null || body.getCandidates() == null || body.getCandidates().isEmpty()) {
                log.error("❌ [AI {}] 응답 결과 없음 (Body or Candidates is null)", taskName);
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            log.info("✅ [AI {}] 성공 ({}ms)", taskName, System.currentTimeMillis() - startTime);
            return body;

        } catch (HttpStatusCodeException e) {
            log.error("❌ [AI {}] HTTP 오류 - 상태코드: {}, 응답: {}", taskName, e.getStatusCode(), e.getResponseBodyAsString());
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        } catch (Exception e) {
            log.error("❌ [AI {}] 통신 오류", taskName, e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * 텍스트 임베딩을 생성합니다.
     *
     * @param requestBody 임베딩 요청 객체
     * @param apiKey      Google API 키
     * @param url         임베딩 API URL
     * @return 임베딩 응답 객체 (벡터 포함)
     */
    @CircuitBreaker(name = "gemini")
    @Retry(name = "gemini")
    public GeminiEmbeddingResponse generateEmbedding(
            GeminiEmbeddingRequest requestBody,
            String apiKey,
            String url) {

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        // [Observability] 분산 추적을 위한 TraceID 주입
        String traceId = MDC.get(MdcConstants.TRACE_ID);
        if (traceId != null) {
            headers.add("X-Request-ID", traceId);
        }

        // [Fix] Query Parameter 방식 적용
        String finalUrl = url + "?key=" + apiKey;

        try {
            ResponseEntity<GeminiEmbeddingResponse> response = restTemplate
                    .exchange(
                            Objects.requireNonNull(finalUrl),
                            HttpMethod.POST,
                            new HttpEntity<>(requestBody, headers),
                            GeminiEmbeddingResponse.class);

            if (response.getBody() == null || response.getBody().getEmbedding() == null) {
                log.error("❌ [AI Embedding] 임베딩 응답 본문이 비어있습니다.");
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            return response.getBody();

        } catch (HttpStatusCodeException e) {
            log.error("❌ [AI Embedding] HTTP 오류 발생 - 상태코드: {}, 응답내용: {}", e.getStatusCode(),
                    e.getResponseBodyAsString());
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        } catch (Exception e) {
            log.error("❌ [AI Embedding] API 통신 중 알 수 없는 오류 발생", e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * 이미지 URL로부터 데이터를 다운로드하고 Base64로 인코딩합니다.
     *
     * @param imageUrl 다운로드할 이미지의 URL
     * @return MIME 타입과 Base64 데이터를 포함한 페이로드 (Google Gemini API 요구사항 준수)
     * @throws BusinessException 다운로드 실패 시
     */
    public ImagePayload downloadImage(String imageUrl) {
        try {
            ResponseEntity<byte[]> res = restTemplate.getForEntity(Objects.requireNonNull(imageUrl), byte[].class);
            byte[] bytes = res.getBody();

            if (bytes == null || bytes.length == 0)
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);

            String mimeType = Optional.ofNullable(res.getHeaders().getContentType())
                    .map(MediaType::toString)
                    .orElseGet(() -> guessMimeType(imageUrl));

            return new ImagePayload(mimeType, Base64.getEncoder().encodeToString(bytes));
        } catch (Exception e) {
            log.error("❌ [이미지 다운로드 실패] URL: {}", imageUrl);
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    private String guessMimeType(String url) {
        String lower = url.toLowerCase();
        if (lower.endsWith(".png"))
            return "image/png";
        if (lower.endsWith(".webp"))
            return "image/webp";
        if (lower.endsWith(".gif"))
            return "image/gif";
        return "image/jpeg";
    }

    /**
     * 텍스트 내에서 JSON 객체({...})를 추출합니다.
     * <p>
     * LLM이 서론/결론과 함께 JSON을 출력하는 경우가 많아, 정규식을 이용해 순수 JSON 파트만 발췌합니다.
     * </p>
     */
    public String extractJsonObject(String text) {
        Matcher matcher = JSON_OBJECT_PATTERN.matcher(text);
        return matcher.find() ? matcher.group() : text.trim();
    }

    /**
     * LLM 응답 텍스트를 파싱하여 장면별 대본 리스트로 변환합니다.
     * <p>
     * JSON Array 파싱을 시도하고, 실패 시 텍스트 자체를 반환하거나 빈 리스트를 제공하는 등
     * 방어적인 파싱 로직을 수행합니다.
     * </p>
     *
     * @param jsonText     LLM 응답 텍스트 (JSON 포함 가능성)
     * @param requiredSize 필요한 장면 수 (부족한 경우 빈 문자열로 채움)
     * @return 정제된 대본 리스트
     */
    public List<String> parseScriptResponse(String jsonText, int requiredSize) {
        try {
            Matcher matcher = JSON_ARRAY_PATTERN.matcher(jsonText);
            String json = matcher.find() ? matcher.group() : jsonText.trim();
            JsonNode node = objectMapper.readTree(json);

            List<String> result = new ArrayList<>();
            if (node.isArray()) {
                for (JsonNode n : node) {
                    if (n.isTextual())
                        result.add(n.asText());
                    else if (n.has("script")) {
                        JsonNode s = n.get("script");
                        if (s.isTextual())
                            result.add(s.asText());
                        else if (s.isArray())
                            result.add(String.join(" ", objectMapper.convertValue(s, new TypeReference<List<String>>() {
                            })));
                    }
                }
            }
            while (result.size() < requiredSize)
                result.add("");
            return result;
        } catch (Exception e) {
            log.error("❌ [AI 대본 파싱 실패] 원문:\n{}", jsonText);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * [User Video Workflow - Step 1]
     * JSON Array를 파싱하여 ScriptOnlySegment 리스트로 변환합니다.
     */
    public List<GeminiResponse.ScriptOnlySegment> parseUserEditScriptOnlyResponse(String jsonText) {
        try {
            Matcher matcher = JSON_ARRAY_PATTERN.matcher(jsonText);
            String json = matcher.find() ? matcher.group() : jsonText.trim();

            return objectMapper.readValue(json, new TypeReference<List<GeminiResponse.ScriptOnlySegment>>() {
            });
        } catch (Exception e) {
            log.error("❌ [AI 사용자 대본(ScriptOnly) 파싱 실패] 원문:\n{}", jsonText);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * [User Video Workflow - Step 2]
     * JSON Array를 파싱하여 ScriptSegment 리스트로 변환합니다.
     */
    public List<GeminiResponse.ScriptSegment> parseUserEditGuideResponse(String jsonText) {
        try {
            Matcher matcher = JSON_ARRAY_PATTERN.matcher(jsonText);
            String json = matcher.find() ? matcher.group() : jsonText.trim();

            return objectMapper.readValue(json, new TypeReference<List<GeminiResponse.ScriptSegment>>() {
            });
        } catch (Exception e) {
            log.error("❌ [AI 사용자 액션 가이드 파싱 실패] 원문:\n{}", jsonText);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    public record ImagePayload(String mimeType, String base64Data) {
    }

    /**
     * 두 벡터 간의 코사인 유사도를 계산합니다.
     */
    public double calculateCosineSimilarity(List<Float> vectorA, List<Float> vectorB) {
        if (vectorA == null || vectorB == null)
            return 0.0;
        if (vectorA.size() != vectorB.size())
            return 0.0;

        double dotProduct = 0.0;
        double normA = 0.0;
        double normB = 0.0;

        for (int i = 0; i < vectorA.size(); i++) {
            dotProduct += vectorA.get(i) * vectorB.get(i);
            normA += Math.pow(vectorA.get(i), 2);
            normB += Math.pow(vectorB.get(i), 2);
        }

        if (normA == 0 || normB == 0)
            return 0.0;
        return dotProduct / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * 응답 객체에서 텍스트를 추출하고 안전성 검사를 수행합니다.
     * <p>
     * 모든 Gemini 호출에 공통적으로 적용되는 Safety Block 체크 및 파싱 로직을 여기서 중앙 관리합니다.
     * </p>
     *
     * @param response Gemini API 응답 객체
     * @return 추출된 텍스트
     * @throws BusinessException 응답이 비어있거나, 안전 정책에 의해 차단되었거나, 파싱 실패 시
     */
    public String extractTextFromResponse(GeminiResponse response) {
        if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
            throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
        }

        GeminiResponse.Candidate candidate = response.getCandidates().get(0);

        if ("SAFETY".equalsIgnoreCase(candidate.getFinishReason())) {
            log.warn("⛔ [Safety Block] 콘텐츠 생성이 안전 설정에 의해 차단되었습니다. SafetyRatings: {}",
                    candidate.getSafetyRatings());
            throw new BusinessException(ErrorCode.GEMINI_SAFETY_BLOCK);
        }

        try {
            return candidate.getContent().getParts().get(0).getText();
        } catch (Exception e) {
            log.error("❌ 응답 텍스트 추출 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.GEMINI_PARSING_ERROR);
        }
    }
}
