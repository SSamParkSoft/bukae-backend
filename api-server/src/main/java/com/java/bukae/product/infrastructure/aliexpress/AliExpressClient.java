package com.java.bukae.product.infrastructure.aliexpress;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliSearchRawResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressClient {

    private final RestTemplate restTemplate;

    @Value("${aliexpress.app-key}")
    private String appKey;

    @Value("${aliexpress.app-secret}")
    private String appSecret;

    @Value("${aliexpress.tracking-id:bukae}")
    private String defaultTrackingId;

    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";

    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice, String userTrackingId) {
        // [고도화] 사용자 ID가 없으면 운영자 ID로 안전하게 Fallback
        String finalTrackingId = (userTrackingId != null && !userTrackingId.isBlank())
                ? userTrackingId : defaultTrackingId;

        log.info("📡 [AliExpress API] 호출: Keyword=[{}], TrackingID=[{}]", keyword, finalTrackingId);

        Map<String, String> params = new HashMap<>();
        params.put("app_key", appKey);
        params.put("method", METHOD_QUERY);
        params.put("timestamp", String.valueOf(Instant.now().toEpochMilli()));
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "sha256");
        params.put("keywords", keyword);
        params.put("tracking_id", finalTrackingId);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");
        params.put("fields", "product_id,product_title,product_main_image_url,original_price,sale_price,promotion_link,evaluate_rate");

        if (maxPrice != null) params.put("max_sale_price", String.valueOf(maxPrice));

        // 서명 생성 및 요청
        params.put("sign", generateSignature(params));

        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(API_BASE_URL).queryParam("method", METHOD_QUERY);
        params.forEach((k, v) -> { if (!k.equals("method")) builder.queryParam(k, v); });

        try {
            return restTemplate.getForObject(builder.build().encode().toUri(), AliSearchRawResponse.class);
        } catch (Exception e) {
            log.error("❌ [AliExpress API] 통신 에러: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    private String generateSignature(Map<String, String> params) {
        TreeMap<String, String> sortedParams = new TreeMap<>(params);
        StringBuilder query = new StringBuilder();
        sortedParams.forEach((k, v) -> { if (v != null && !v.isEmpty()) query.append(k).append(v); });
        try {
            SecretKeySpec secretKey = new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secretKey);
            byte[] bytes = mac.doFinal(query.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) { throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR); }
    }
}