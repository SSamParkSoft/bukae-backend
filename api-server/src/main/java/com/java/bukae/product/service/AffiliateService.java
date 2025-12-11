package com.java.bukae.product.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.product.util.CoupangSigner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AffiliateService {

    private final ObjectMapper objectMapper;
    private final CoupangSigner coupangSigner; // [주입] 유틸 사용

    private static final String BASE_URL = "https://api-gateway.coupang.com";

    /**
     * 원본 URL을 파트너스(수익화) URL로 변환합니다.
     */
    public String generateAffiliateLink(String originalUrl, String existingPartnersLink, ShoppingMall mall) {

        // 1. 유저가 이미 파트너스 링크를 넣었다면 그대로 사용
        if (existingPartnersLink != null && !existingPartnersLink.isBlank()) {
            return existingPartnersLink;
        }

        // 2. 원본 URL도 없다면 변환 불가
        if (originalUrl == null || originalUrl.isBlank()) {
            return null;
        }

        // 3. 쇼핑몰별 API 호출 로직
        try {
            switch (mall) {
                case COUPANG:
                    return generateCoupangLink(originalUrl);
                default:
                    log.warn("지원하지 않는 쇼핑몰 자동 변환입니다: {}", mall);
                    return originalUrl;
            }
        } catch (Exception e) {
            log.error("링크 변환 실패 (URL: {}): {}", originalUrl, e.getMessage());
            return originalUrl;
        }
    }

    /**
     * 쿠팡 딥링크 생성 (POST 요청)
     */
    private String generateCoupangLink(String originalUrl) throws Exception {
        log.info("쿠팡 딥링크 생성 시도: {}", originalUrl);

        String method = "POST";
        String path = "/v2/providers/affiliate_open_api/apis/openapi/v1/deeplink";

        String jsonBody = objectMapper.writeValueAsString(Map.of(
                "coupangUrls", List.of(originalUrl),
                "subId", "bukae_auto_gen"
        ));

        // [수정] Signer 유틸 사용 (query는 null)
        String authorization = coupangSigner.generateAuthorizationHeader(method, path, null);

        String fullUrl = BASE_URL + path;
        URL url = new URL(fullUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();

        conn.setRequestMethod(method);
        conn.setRequestProperty("Authorization", authorization);
        conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            byte[] input = jsonBody.getBytes(StandardCharsets.UTF_8);
            os.write(input, 0, input.length);
        }

        int status = conn.getResponseCode();
        BufferedReader br;
        if (status >= 200 && status < 300) {
            br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
        } else {
            br = new BufferedReader(new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8));
            log.error("쿠팡 API 오류 응답 코드: {}", status);
        }

        StringBuilder responseSb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            responseSb.append(line);
        }
        br.close();

        if (status != 200) {
            throw new RuntimeException("쿠팡 API 호출 실패: " + responseSb.toString());
        }

        JsonNode rootNode = objectMapper.readTree(responseSb.toString());
        JsonNode dataNode = rootNode.path("data");

        if (dataNode.isArray() && !dataNode.isEmpty()) {
            String shortenUrl = dataNode.get(0).path("shortenUrl").asText();
            if (shortenUrl != null && !shortenUrl.isBlank()) {
                log.info("딥링크 변환 성공: {}", shortenUrl);
                return shortenUrl;
            }
        }

        throw new RuntimeException("쿠팡 API 응답에 딥링크가 없습니다.");
    }
}