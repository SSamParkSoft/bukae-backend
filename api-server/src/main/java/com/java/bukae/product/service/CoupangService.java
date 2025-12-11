package com.java.bukae.product.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.product.util.CoupangSigner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class CoupangService {

    private final ObjectMapper objectMapper;
    private final CoupangSigner coupangSigner;

    private static final String BASE_URL = "https://api-gateway.coupang.com";

    // 1. 키워드 검색
    public JsonNode searchProducts(String keyword, int limit) {
        String path = "/v2/providers/affiliate_open_api/apis/openapi/products/search";
        String encodedKeyword = URLEncoder.encode(keyword, StandardCharsets.UTF_8);
        String query = String.format("?keyword=%s&limit=%d", encodedKeyword, limit);

        return sendRequest(path, query);
    }

    // 2. 골드박스 (특가)
    public JsonNode getGoldBoxProducts() {
        String path = "/v2/providers/affiliate_open_api/apis/openapi/products/goldbox";
        return sendRequest(path, "");
    }

    // 3. 카테고리별 베스트
    public JsonNode getBestSellingProducts(int categoryId, int limit) {
        String path = "/v2/providers/affiliate_open_api/apis/openapi/products/bestcategories/" + categoryId;
        String query = String.format("?limit=%d", limit);
        return sendRequest(path, query);
    }

    // ================= [공통 요청 메서드] =================

    private JsonNode sendRequest(String path, String query) {
        try {
            String method = "GET"; // [고정] 여기서 상수로 선언

            String authorization = coupangSigner.generateAuthorizationHeader(method, path, query);

            String fullUrl = BASE_URL + path + (query != null ? query : "");

            URL url = new URL(fullUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();

            conn.setRequestMethod(method); // "GET" 설정
            conn.setRequestProperty("Authorization", authorization);
            conn.setRequestProperty("Content-Type", "application/json");

            int responseCode = conn.getResponseCode();
            if (responseCode != 200) {
                log.error("쿠팡 API 오류 응답 코드: {}", responseCode);
                throw new RuntimeException("쿠팡 API 요청 실패: " + responseCode);
            }

            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }

            return objectMapper.readTree(sb.toString()).path("data");

        } catch (Exception e) {
            log.error("쿠팡 API 통신 실패: {}", e.getMessage());
            throw new RuntimeException("쿠팡 API 연동 중 오류 발생", e);
        }
    }
}