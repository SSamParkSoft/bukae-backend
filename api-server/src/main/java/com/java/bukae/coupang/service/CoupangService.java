package com.java.bukae.coupang.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.coupang.dto.CoupangProductDto;
import com.java.bukae.coupang.dto.DeepLinkRequest;
import com.java.bukae.coupang.dto.DeepLinkResponse;
import com.java.bukae.coupang.util.CoupangSigner;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class CoupangService {

    private final ObjectMapper objectMapper;
    private final CoupangSigner coupangSigner;

    private static final String BASE_URL = "https://api-gateway.coupang.com";

    // 딥링크 생성 (실패 시 예외 발생)
    public DeepLinkResponse generateDeepLink(DeepLinkRequest request, String subId) {
        String originalUrl = request.getOriginalUrl();
        log.info("[Coupang] 딥링크 변환 요청: SubId={}, URL={}", subId, originalUrl);

        try {
            String method = "POST";
            String path = "/v2/providers/affiliate_open_api/apis/openapi/v1/deeplink";

            String jsonBody = objectMapper.writeValueAsString(Map.of(
                    "coupangUrls", List.of(originalUrl),
                    "subId", subId
            ));

            String authorization = coupangSigner.generateAuthorizationHeader(method, path, null);

            HttpURLConnection conn = createConnection(BASE_URL + path, method, authorization);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }

            JsonNode rootNode = getResponse(conn);
            JsonNode dataNode = rootNode.path("data");

            if (dataNode.isArray() && !dataNode.isEmpty()) {
                String shortenUrl = dataNode.get(0).path("shortenUrl").asText();
                return new DeepLinkResponse(originalUrl, shortenUrl);
            }

            log.warn("[Coupang] 딥링크 응답 데이터 없음");
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("[Coupang] 딥링크 변환 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    // ================= [상품 검색 및 조회] =================

    public List<CoupangProductDto> searchProducts(String keyword, int limit) {
        if (keyword == null || keyword.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }

        String path = "/v2/providers/affiliate_open_api/apis/openapi/products/search";
        String encodedKeyword = URLEncoder.encode(keyword, StandardCharsets.UTF_8);
        String query = String.format("?keyword=%s&limit=%d", encodedKeyword, limit);

        return fetchAndMap(path, query);
    }

    public List<CoupangProductDto> getGoldBoxProducts() {
        String path = "/v2/providers/affiliate_open_api/apis/openapi/products/goldbox";
        return fetchAndMap(path, "");
    }

    public List<CoupangProductDto> getBestProducts(int categoryId, int limit) {
        String path = "/v2/providers/affiliate_open_api/apis/openapi/products/bestcategories/" + categoryId;
        String query = String.format("?limit=%d", limit);
        return fetchAndMap(path, query);
    }

    // ================= [Helper Methods] =================

    private List<CoupangProductDto> fetchAndMap(String path, String query) {
        try {
            String method = "GET";
            String authorization = coupangSigner.generateAuthorizationHeader(method, path, query);
            String fullUrl = BASE_URL + path + (query != null ? query : "");

            HttpURLConnection conn = createConnection(fullUrl, method, authorization);
            JsonNode rootNode = getResponse(conn);

            return mapJsonToDto(rootNode.path("data"));

        } catch (Exception e) {
            log.error("[Coupang] 상품 조회 실패 (Path: {}): {}", path, e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private HttpURLConnection createConnection(String fullUrl, String method, String authorization) throws IOException {
        URL url = new URL(fullUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setRequestProperty("Authorization", authorization);
        conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");

        // 타임아웃 5초 설정 (무한 대기 방지)
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        return conn;
    }

    private JsonNode getResponse(HttpURLConnection conn) throws IOException {
        int status = conn.getResponseCode();
        boolean isSuccess = status >= 200 && status < 300;

        BufferedReader br = new BufferedReader(new InputStreamReader(
                isSuccess ? conn.getInputStream() : conn.getErrorStream(), StandardCharsets.UTF_8));

        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);

        if (!isSuccess) {
            log.error("🚨 Coupang API Error - Status: {}, Body: {}", status, sb);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }

        return objectMapper.readTree(sb.toString());
    }

    private List<CoupangProductDto> mapJsonToDto(JsonNode jsonArray) {
        List<CoupangProductDto> list = new ArrayList<>();
        if (jsonArray != null && jsonArray.isArray()) {
            for (JsonNode node : jsonArray) {
                list.add(CoupangProductDto.builder()
                        .name(node.path("productName").asText())
                        .price(node.path("productPrice").asInt(0))
                        .imageUrl(node.path("productImage").asText())
                        .productUrl(node.path("productUrl").asText())
                        .isRocket(node.path("isRocket").asBoolean(false))
                        .build());
            }
        }
        return list;
    }
}