package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <h2>Gemini API 실행 엔진</h2>
 * <p>
 * 비즈니스 로직을 제외한 저수준의 통신, 이미지 다운로드, JSON 파싱을 전담합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeminiProcessor {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    private static final Pattern JSON_ARRAY_PATTERN = Pattern.compile("\\[.*?]", Pattern.DOTALL);
    private static final Pattern JSON_OBJECT_PATTERN = Pattern.compile("\\{.*}", Pattern.DOTALL);

    /**
     * 공통 API 송신 로직
     */
    public GeminiResponse sendRequest(GeminiRequest requestBody, String apiKey, String url, String taskName) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-goog-api-key", apiKey);

        long startTime = System.currentTimeMillis();
        try {
            ResponseEntity<GeminiResponse> response = restTemplate.exchange(
                    url, HttpMethod.POST, new HttpEntity<>(requestBody, headers), GeminiResponse.class);

            if (response.getBody() == null || response.getBody().getCandidates().isEmpty()) {
                log.error("❌ [AI {}] 응답 결과 없음", taskName);
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            log.info("✅ [AI {}] 성공 ({}ms)", taskName, System.currentTimeMillis() - startTime);
            return response.getBody();

        } catch (HttpStatusCodeException e) {
            log.error("❌ [AI {}] HTTP 오류 - 상태코드: {}, 응답: {}", taskName, e.getStatusCode(), e.getResponseBodyAsString());
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        } catch (Exception e) {
            log.error("❌ [AI {}] 통신 오류", taskName, e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * 이미지 다운로드 및 Base64 변환
     */
    public ImagePayload downloadImage(String imageUrl) {
        try {
            ResponseEntity<byte[]> res = restTemplate.getForEntity(imageUrl, byte[].class);
            byte[] bytes = res.getBody();

            if (bytes == null || bytes.length == 0) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);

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
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/jpeg";
    }

    /**
     * JSON 추출 및 대본 파싱 로직 (기존 복잡한 로직 보존)
     */
    public String extractJsonObject(String text) {
        Matcher matcher = JSON_OBJECT_PATTERN.matcher(text);
        return matcher.find() ? matcher.group() : text.trim();
    }

    public List<String> parseScriptResponse(String jsonText, int requiredSize) {
        try {
            Matcher matcher = JSON_ARRAY_PATTERN.matcher(jsonText);
            String json = matcher.find() ? matcher.group() : jsonText.trim();
            JsonNode node = objectMapper.readTree(json);

            List<String> result = new ArrayList<>();
            if (node.isArray()) {
                for (JsonNode n : node) {
                    if (n.isTextual()) result.add(n.asText());
                    else if (n.has("script")) {
                        JsonNode s = n.get("script");
                        if (s.isTextual()) result.add(s.asText());
                        else if (s.isArray()) result.add(String.join(" ", objectMapper.convertValue(s, new TypeReference<List<String>>() {})));
                    }
                }
            }
            while (result.size() < requiredSize) result.add("");
            return result;
        } catch (Exception e) {
            log.error("❌ [AI 대본 파싱 실패] 원문:\n{}", jsonText);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    public record ImagePayload(String mimeType, String base64Data) {}
}