package com.java.bukae.gemini.service;

import com.java.bukae.gemini.dto.GeminiRequest;
import com.java.bukae.gemini.dto.GeminiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Base64;
import java.util.List;

@Slf4j
@Service
public class GeminiClient {

    private final RestTemplate restTemplate;

    @Value("${gemini.api.key}")
    private String apiKey;

    public GeminiClient() {
        this.restTemplate = new RestTemplate();
    }

    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("Gemini 분석 요청 시작: {}", imageUrl);
        final String apiUrl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey;

        try {
            // 1. 이미지 다운로드
            byte[] imageBytes = restTemplate.getForObject(imageUrl, byte[].class);
            if (imageBytes == null) {
                throw new IllegalStateException("이미지 다운로드 실패: " + imageUrl);
            }

            // 2. Base64 인코딩
            String base64Image = Base64.getEncoder().encodeToString(imageBytes);

            // 3. MIME 타입 추론 (간단한 방식)
            String mimeType = "image/jpeg"; // 기본값
            if (imageUrl.toLowerCase().endsWith(".png")) {
                mimeType = "image/png";
            }

            // 4. 요청 본문 생성 (상품 설명 포함)
            String prompt = String.format(
                "다음은 '%s'라는 상품에 대한 설명입니다. 이 설명과 관련된 아래 이미지를 보고, 이미지의 특징과 내용을 자세히 설명해주세요.",
                productDescription
            );
            GeminiRequest.Part textPart = GeminiRequest.Part.fromText(prompt);
            GeminiRequest.Part imagePart = GeminiRequest.Part.fromImage(mimeType, base64Image);
            GeminiRequest.Content content = new GeminiRequest.Content(List.of(textPart, imagePart));
            GeminiRequest requestBody = new GeminiRequest(List.of(content));

            // 5. API 호출
            HttpHeaders headers = new HttpHeaders();
            headers.add("Content-Type", "application/json");
            HttpEntity<GeminiRequest> httpEntity = new HttpEntity<>(requestBody, headers);

            ResponseEntity<GeminiResponse> responseEntity = restTemplate.exchange(apiUrl, HttpMethod.POST, httpEntity, GeminiResponse.class);

            // 6. 결과 파싱 및 반환
            GeminiResponse response = responseEntity.getBody();
            if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
                throw new IllegalStateException("Gemini API로부터 유효한 응답을 받지 못했습니다.");
            }
            String resultText = response.getCandidates().get(0).getContent().getParts().get(0).getText();
            log.info("Gemini 분석 성공: {}", imageUrl);
            return resultText;

        } catch (Exception e) {
            log.error("Gemini 이미지 분석 중 오류 발생 (URL: {}): {}", imageUrl, e.getMessage());
            // 실제 운영에서는 좀 더 정교한 예외 처리가 필요합니다.
            throw new RuntimeException("Gemini API 호출에 실패했습니다.", e);
        }
    }
}