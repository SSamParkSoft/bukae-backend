package com.java.bukae.product.infrastructure.aliexpress;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliSearchRawResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StopWatch;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.TreeMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${aliexpress.app-key}") private String appKey;
    @Value("${aliexpress.app-secret}") private String appSecret;
    @Value("${aliexpress.tracking-id:bukae}") private String defaultTrackingId;

    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";
    private static final String SIGN_ALGORITHM = "HmacSHA256";

    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice, String userTrackingId, Integer pageSize) {
        String finalTrackingId = StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;
        int finalPageSize = (pageSize != null && pageSize > 0) ? Math.min(pageSize, 50) : 20;

        TreeMap<String, String> params = createBaseParams(METHOD_QUERY);
        params.put("keywords", keyword);
        params.put("page_size", String.valueOf(finalPageSize));
        params.put("page_no", "1");
        params.put("tracking_id", finalTrackingId);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");

        // ⭐️ 중요: 상세 정보를 위해 fields 확장
        params.put("fields", "product_id,product_title,product_main_image_url,product_small_image_urls,target_sale_price,target_original_price,target_sale_price_currency,discount,promotion_link,evaluate_rate,shop_name,shop_url,first_level_category_name,second_level_category_name,lastest_volume,commission_rate");

        if (maxPrice != null) {
            params.put("max_sale_price", String.valueOf(maxPrice));
        }

        return execute(params, AliSearchRawResponse.class);
    }

    private <T> T execute(TreeMap<String, String> params, Class<T> responseType) {
        params.put("sign", generateSignature(params));
        URI requestUri = buildRequestUri(params);
        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [알리 API] 호출 시작 | 메서드: [{}]", params.get("method"));
            String rawJsonResponse = restTemplate.getForObject(requestUri, String.class);
            stopWatch.stop();

            logCondensedRawJson(rawJsonResponse);

            if (!StringUtils.hasText(rawJsonResponse)) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 서버 응답이 비어있습니다.");
            }

            T response = objectMapper.readValue(rawJsonResponse, responseType);
            validateResponseStatus(response);
            return response;

        } catch (Exception e) {
            log.error("❌ [알리 API] 통신/파싱 에러: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private void logCondensedRawJson(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode productsNode = root.elements().next().path("resp_result").path("result").path("products").path("product");
            if (productsNode.isArray() && !productsNode.isEmpty()) {
                log.info("📥 [알리 API] 수신 완료 | 총 {}건 중 첫 번째 샘플 출력:\n{}",
                        productsNode.size(), objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(productsNode.get(0)));
            }
        } catch (Exception ignored) {}
    }

    private TreeMap<String, String> createBaseParams(String method) {
        TreeMap<String, String> params = new TreeMap<>();
        params.put("app_key", appKey);
        params.put("method", method);
        params.put("timestamp", String.valueOf(Instant.now().toEpochMilli()));
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "sha256");
        return params;
    }

    private String generateSignature(TreeMap<String, String> params) {
        StringBuilder query = new StringBuilder();
        params.forEach((k, v) -> { if (StringUtils.hasText(v)) query.append(k).append(v); });
        try {
            SecretKeySpec secretKey = new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), SIGN_ALGORITHM);
            Mac mac = Mac.getInstance(SIGN_ALGORITHM);
            mac.init(secretKey);
            byte[] bytes = mac.doFinal(query.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) { throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR); }
    }

    private URI buildRequestUri(TreeMap<String, String> params) {
        MultiValueMap<String, String> multiValueMap = new LinkedMultiValueMap<>();
        params.forEach(multiValueMap::add);
        return UriComponentsBuilder.fromUriString(API_BASE_URL).queryParams(multiValueMap).build().encode().toUri();
    }

    private void validateResponseStatus(Object response) {
        if (response instanceof AliSearchRawResponse res) {
            if (res.getRespCode() != null && res.getRespCode() != 200 && res.getRespCode() != 0) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, res.getRespMsg());
            }
        }
    }
}