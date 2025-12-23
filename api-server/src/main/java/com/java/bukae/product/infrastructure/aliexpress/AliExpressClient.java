package com.java.bukae.product.infrastructure.aliexpress;

import com.fasterxml.jackson.databind.ObjectMapper; // ✨ 추가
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
    private final ObjectMapper objectMapper; // ✨ JSON 수동 파싱을 위한 매퍼 주입

    @Value("${aliexpress.app-key}")
    private String appKey;

    @Value("${aliexpress.app-secret}")
    private String appSecret;

    @Value("${aliexpress.tracking-id:bukae}")
    private String defaultTrackingId;

    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";

    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice, String userTrackingId) {
        String finalTrackingId = (userTrackingId != null && !userTrackingId.isBlank())
                ? userTrackingId : defaultTrackingId;

        log.info("📡 [AliExpress API] 호출 준비 | Keyword: [{}], TrackingID: [{}]", keyword, finalTrackingId);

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

        params.put("sign", generateSignature(params));

        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(API_BASE_URL).queryParam("method", METHOD_QUERY);
        params.forEach((k, v) -> { if (!k.equals("method")) builder.queryParam(k, v); });

        URI finalUri = builder.build().encode().toUri();

        try {
            // ⭐️ [변경 포인트] DTO로 바로 받지 않고 String 으로 수신
            String rawJsonResponse = restTemplate.getForObject(finalUri, String.class);

            // 🔍 [QA/QC 핵심] 실제 알리 서버가 보낸 Body 전체를 로그로 출력
            log.info("📦 [AliExpress API] RAW RESPONSE BODY: {}", rawJsonResponse);

            if (rawJsonResponse == null) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "응답 바디가 비어 있습니다.");
            }

            // 수동으로 DTO 변환 (여기서 에러가 나면 DTO 구조가 틀린 것임)
            return objectMapper.readValue(rawJsonResponse, AliSearchRawResponse.class);

        } catch (Exception e) {
            log.error("❌ [AliExpress API] 처리 중 오류 발생: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 API 응답 처리 실패");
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