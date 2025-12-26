package com.java.bukae.product.infrastructure.aliexpress;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliDetailRawResponse;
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

    @Value("${aliexpress.app-key}")
    private String appKey;

    @Value("${aliexpress.app-secret}")
    private String appSecret;

    @Value("${aliexpress.tracking-id:bukae}")
    private String defaultTrackingId;

    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";
    private static final String METHOD_DETAIL = "aliexpress.affiliate.productdetail.get";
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
        params.put("fields", "product_id,product_title,product_main_image_url,original_price,sale_price,promotion_link,evaluate_rate");

        if (maxPrice != null) {
            params.put("max_sale_price", String.valueOf(maxPrice));
        }

        return execute(params, AliSearchRawResponse.class);
    }

    public AliDetailRawResponse fetchProductDetail(String productId, String userTrackingId) {
        String finalTrackingId = StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;

        TreeMap<String, String> params = createBaseParams(METHOD_DETAIL);
        params.put("product_ids", productId);
        params.put("tracking_id", finalTrackingId);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");
        params.put("country", "KR");
        params.put("fields", "product_id,product_title,product_main_image_url,product_small_image_urls,original_price,sale_price,promotion_link,evaluate_rate,shop_name,shop_url,first_level_category_name,discount,lastest_volume");

        return execute(params, AliDetailRawResponse.class);
    }

    /**
     * 공통 실행 로직: 서명 생성, 통신, 지능형 로그 기록 및 응답 검증
     */
    private <T> T execute(TreeMap<String, String> params, Class<T> responseType) {
        params.put("sign", generateSignature(params));

        URI requestUri = buildRequestUri(params);
        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [알리 API] 호출 시작 | 메서드: [{}]", params.get("method"));

            String rawJsonResponse = restTemplate.getForObject(requestUri, String.class);
            stopWatch.stop();

            // ⭐️ [QA/QC] 한글화 및 요약 로깅 적용
            logCondensedRawJson(rawJsonResponse);

            if (!StringUtils.hasText(rawJsonResponse)) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 서버로부터 빈 응답을 받았습니다.");
            }

            T response = objectMapper.readValue(rawJsonResponse, responseType);
            validateResponseStatus(response);

            return response;

        } catch (JsonProcessingException e) {
            log.error("❌ [알리 API] JSON 파싱 에러: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "데이터 규격이 일치하지 않습니다.");
        } catch (Exception e) {
            log.error("❌ [알리 API] 통신 장애: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리익스프레스 API 통신 중 오류가 발생했습니다.");
        }
    }

    /**
     * 🔍 [지능형 로깅] 여러 상품이 응답으로 오면 첫 번째 상품만 추출하여 한글 로그로 출력합니다.
     */
    private void logCondensedRawJson(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            // 알리익스프레스 공통 응답 경로 탐색 (Search와 Detail 공통)
            JsonNode responseNode = root.elements().next(); // 첫 번째 루트 노드 (메서드명_response)
            JsonNode resultNode = responseNode.path("resp_result").path("result");
            JsonNode productsNode = resultNode.path("products").path("product");

            if (productsNode.isArray() && !productsNode.isEmpty()) {
                int totalCount = productsNode.size();
                // 원본을 건드리지 않기 위해 복사본 생성 후 첫 번째 요소만 유지
                JsonNode firstItem = productsNode.get(0);

                log.info("📥 [알리 API] 원본 응답 수신 완료 | 총 건수: {}건", totalCount);
                if (totalCount > 1) {
                    log.info("📦 [알리 API] 샘플 데이터 (첫 번째 상품만 출력):\n{}",
                            objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(firstItem));
                } else {
                    log.info("📦 [알리 API] 상세 데이터:\n{}",
                            objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(firstItem));
                }
            } else {
                log.warn("📥 [알리 API] 응답 수신 성공했으나 데이터가 비어 있습니다(0건).");
                log.debug("🔍 [알리 API 전체 응답]: {}", rawJson);
            }
        } catch (Exception e) {
            log.warn("⚠️ [알리 API] 로깅 처리 중 오류가 발생했으나 프로세스는 계속 진행합니다. (사유: {})", e.getMessage());
        }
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
        params.forEach((k, v) -> {
            if (StringUtils.hasText(v)) query.append(k).append(v);
        });

        try {
            SecretKeySpec secretKey = new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), SIGN_ALGORITHM);
            Mac mac = Mac.getInstance(SIGN_ALGORITHM);
            mac.init(secretKey);
            byte[] bytes = mac.doFinal(query.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }

    private URI buildRequestUri(TreeMap<String, String> params) {
        MultiValueMap<String, String> multiValueMap = new LinkedMultiValueMap<>();
        params.forEach(multiValueMap::add);
        return UriComponentsBuilder.fromUriString(API_BASE_URL).queryParams(multiValueMap).build().encode().toUri();
    }

    private void validateResponseStatus(Object response) {
        if (response instanceof AliSearchRawResponse res) {
            checkCode(res.getRespCode(), res.getRespMsg());
        } else if (response instanceof AliDetailRawResponse res) {
            if (res.getRespResult() != null) {
                checkCode(res.getRespResult().getRespCode(), res.getRespResult().getRespMsg());
            }
        }
    }

    private void checkCode(Integer code, String msg) {
        if (code != null && code != 200 && code != 0) {
            log.error("⚠️ [알리 API] 비즈니스 에러 발생 | 코드: {}, 메시지: {}", code, msg);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "AliExpress: " + msg);
        }
    }
}