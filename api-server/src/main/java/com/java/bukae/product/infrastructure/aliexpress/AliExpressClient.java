package com.java.bukae.product.infrastructure.aliexpress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliSearchRawResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StopWatch;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.TreeMap;

/**
 * <h2>AliExpress Affiliate API Client (Enterprise Grade)</h2>
 * <p>
 * 알리익스프레스 글로벌 API 규격을 준수하며, 높은 가용성과 추적성을 제공합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${aliexpress.app-key}")
    private String appKey;

    @Value("${aliexpress.app-secret}")
    private String appSecret;

    @Value("${aliexpress.tracking-id:bukae}")
    private String defaultTrackingId;

    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";
    private static final String SIGN_ALGORITHM = "HmacSHA256";

    /**
     * 알리 API 호출 및 데이터 수신
     * @param keyword 검색어 (영문/한글 혼합 가능)
     * @param userTrackingId 사용자별 트래킹 ID
     */
    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice, String userTrackingId, Integer pageSize) {
        String finalTrackingId = (userTrackingId != null && !userTrackingId.isBlank())
                ? userTrackingId : defaultTrackingId;
        int finalPageSize = (pageSize != null && pageSize > 0) ? Math.min(pageSize, 50) : 20;

        // 1. 파라미터 구성 (정렬을 위해 처음부터 TreeMap 사용)
        TreeMap<String, String> params = new TreeMap<>();
        params.put("app_key", appKey);
        params.put("method", METHOD_QUERY);
        params.put("timestamp", String.valueOf(Instant.now().toEpochMilli()));
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "sha256");
        params.put("keywords", keyword);
        params.put("page_size", String.valueOf(finalPageSize)); // ⭐️ 결과 개수 제한 추가
        params.put("page_no", "1"); // 첫 페이지 고정
        params.put("tracking_id", finalTrackingId);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");
        params.put("fields", "product_id,product_title,product_main_image_url,original_price,sale_price,promotion_link,evaluate_rate");

        if (maxPrice != null) {
            params.put("max_sale_price", String.valueOf(maxPrice));
        }

        // 2. 서명(Signature) 생성
        params.put("sign", generateSignature(params));

        // 3. URI 빌드 (Spring의 UriComponentsBuilder 활용으로 인코딩 안전성 확보)
        URI finalUri = buildUri(params);

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [AliExpress API] Request | Keyword: [{}], TrackingID: [{}]", keyword, finalTrackingId);

            // 4. API 호출 (Raw String 수신으로 디버깅 가시성 확보)
            String rawResponse = restTemplate.getForObject(finalUri, String.class);
            stopWatch.stop();

            log.info("📥 [AliExpress API] Response Received | Latency: {}ms", stopWatch.getTotalTimeMillis());
            log.debug("📦 [AliExpress API] Raw Body: {}", rawResponse);

            if (rawResponse == null || rawResponse.isBlank()) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "API 응답 바디가 비어있습니다.");
            }

            // 5. JSON 매핑 및 비즈니스 에러 검증
            AliSearchRawResponse response = objectMapper.readValue(rawResponse, AliSearchRawResponse.class);
            validateBusinessResponse(response);

            return response;

        } catch (BusinessException e) {
            throw e; // 정의된 비즈니스 예외는 그대로 전달
        } catch (Exception e) {
            log.error("❌ [AliExpress API] 시스템 장애 | Error: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 API 호출 중 네트워크 혹은 파싱 장애가 발생했습니다.");
        }
    }

    /**
     * 알리익스프레스 비즈니스 로직 에러 검증
     */
    private void validateBusinessResponse(AliSearchRawResponse response) {
        Integer code = response.getRespCode();
        if (code != null && code != 200 && code != 0) {
            String msg = response.getRespMsg();
            log.error("⚠️ [AliExpress API] Business Error | Code: {}, Message: {}", code, msg);

            // 402 에러 등 특정 케이스에 대한 상세 처리 가능
            if (code == 402) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "유효하지 않은 알리 트래킹 ID입니다.");
            }
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 서버 에러: " + msg);
        }
    }

    /**
     * 공식 문서 규격에 따른 HMAC_SHA256 서명 생성
     */
    private String generateSignature(TreeMap<String, String> params) {
        StringBuilder baseString = new StringBuilder();
        // Business Interface: method 파라미터가 서명 대상에 포함됨
        params.forEach((k, v) -> {
            if (v != null && !v.isBlank()) {
                baseString.append(k).append(v);
            }
        });

        try {
            SecretKeySpec secretKey = new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), SIGN_ALGORITHM);
            Mac mac = Mac.getInstance(SIGN_ALGORITHM);
            mac.init(secretKey);
            byte[] hmacBytes = mac.doFinal(baseString.toString().getBytes(StandardCharsets.UTF_8));

            return bytesToHex(hmacBytes);
        } catch (Exception e) {
            log.error("❌ [AliExpress Sign] 서명 생성 실패", e);
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "API 인증 키 생성을 실패했습니다.");
        }
    }

    private URI buildUri(TreeMap<String, String> params) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(API_BASE_URL)
                .queryParam("method", METHOD_QUERY);

        params.forEach((k, v) -> {
            if (!k.equals("method")) builder.queryParam(k, v);
        });

        return builder.build().encode().toUri();
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }
}