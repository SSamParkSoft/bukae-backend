package com.java.bukae.product.infrastructure.aliexpress;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliDetailRawResponse;
import com.java.bukae.product.dto.AliSearchRawItem;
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
import java.util.List;
import java.util.TreeMap;

/**
 * <h2>AliExpress Open Platform API Client</h2>
 * <p>
 * 알리익스프레스 제휴 API 와의 통신을 전담하는 인프라 스트럭처 계층입니다.
 * 보안 서명(HMAC-SHA256) 생성, API 호출 규격 관리, 응답 데이터의 유효성 검증을 수행합니다.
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

    // API 엔드포인트 및 메서드 정의
    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";
    private static final String METHOD_DETAIL = "aliexpress.affiliate.productdetail.get";
    private static final String SIGN_ALGORITHM = "HmacSHA256";

    /**
     * [상품 검색 API] 키워드 기반으로 알리익스프레스 상품 리스트를 조회합니다.
     */
    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice, String userTrackingId, Integer pageSize) {
        String finalTrackingId = StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;
        int finalPageSize = (pageSize != null && pageSize > 0) ? Math.min(pageSize, 50) : 20;

        // 1. 공통 및 검색 전용 파라미터 구성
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

        // 2. 실행 및 역직렬화
        return execute(params, AliSearchRawResponse.class);
    }

    /**
     * [상품 상세 API] 상품 ID를 기반으로 비디오 소스(이미지 리스트 등)를 포함한 상세 정보를 조회합니다.
     */
    public AliDetailRawResponse fetchProductDetail(String productId, String userTrackingId) {
        String finalTrackingId = StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;

        // 1. 상세 조회 전용 파라미터 구성
        TreeMap<String, String> params = createBaseParams(METHOD_DETAIL);
        params.put("product_ids", productId);
        params.put("tracking_id", finalTrackingId);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");
        params.put("fields", "product_id,product_title,product_main_image_url,product_small_image_urls,original_price,sale_price,promotion_link,evaluate_rate,shop_name,shop_url,first_level_category_name,discount,lastest_volume,promo_code_info");

        // 2. 실행 및 역직렬화
        return execute(params, AliDetailRawResponse.class);
    }

    /**
     * 공통 실행 로직: 서명 생성, 통신, 로그 기록 및 응답 검증을 수행합니다.
     */
    private <T> T execute(TreeMap<String, String> params, Class<T> responseType) {
        // 보안 서명 생성 및 추가
        params.put("sign", generateSignature(params));

        URI requestUri = buildRequestUri(params);
        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [AliExpress API] 호출 시작 | Method: [{}], URI: [{}]", params.get("method"), requestUri);

            String rawJsonResponse = restTemplate.getForObject(requestUri, String.class);
            log.info("🔍 [AliExpress Raw Response] : {}", rawJsonResponse);
            stopWatch.stop();

            if (!StringUtils.hasText(rawJsonResponse)) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 서버로부터 빈 응답을 받았습니다.");
            }

            T response = objectMapper.readValue(rawJsonResponse, responseType);

            // 공통 비즈니스 응답 검증 (추후 AliResponse 인터페이스 도입 시 고도화 가능)
            validateResponseStatus(response);

            // QA를 위한 데이터 샘플링 로그 (검색 응답일 경우에만 출력)
            if (response instanceof AliSearchRawResponse) {
                logSampleProduct((AliSearchRawResponse) response, stopWatch.getTotalTimeMillis());
            }

            return response;

        } catch (JsonProcessingException e) {
            log.error("❌ [AliExpress API] JSON 파싱 에러: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "데이터 규격이 일치하지 않습니다.");
        } catch (Exception e) {
            log.error("❌ [AliExpress API] 통신 장애: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리익스프레스 API 통신 중 오류가 발생했습니다.");
        }
    }

    /**
     * 알리 API 규격에 맞는 공통 파라미터(Base Parameters) 세트를 생성합니다.
     */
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

    /**
     * HMAC-SHA256 알고리즘을 사용하여 보안 서명을 생성합니다.
     */
    private String generateSignature(TreeMap<String, String> params) {
        if (!StringUtils.hasText(appSecret)) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "AliExpress App Secret이 설정되지 않았습니다.");
        }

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
            log.error("❌ [AliExpress Signature] 서명 생성 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }

    /**
     * TreeMap 파라미터를 Spring MultiValueMap 으로 변환하여 URI를 빌드합니다.
     */
    private URI buildRequestUri(TreeMap<String, String> params) {
        MultiValueMap<String, String> multiValueMap = new LinkedMultiValueMap<>();
        params.forEach(multiValueMap::add);

        return UriComponentsBuilder.fromUriString(API_BASE_URL)
                .queryParams(multiValueMap)
                .build()
                .encode()
                .toUri();
    }

    /**
     * 응답 객체의 내부 상태 코드를 확인하여 비즈니스 예외를 던집니다.
     */
    private void validateResponseStatus(Object response) {
        // 리플렉션 대신 instanceof나 공통 필드 추출 방식을 사용할 수 있습니다.
        // 현재는 Search와 Detail의 응답 구조가 유사하므로 수동 검증 혹은 인터페이스화 권장
        if (response instanceof AliSearchRawResponse res) {
            checkCode(res.getRespCode(), res.getRespMsg());
        } else if (response instanceof AliDetailRawResponse res) {
            // AliDetailRawResponse 내부에 getRespCode()가 정의되어 있다고 가정
            if (res.getRespResult() != null) {
                checkCode(res.getRespResult().getRespCode(), res.getRespResult().getRespMsg());
            }
        }
    }

    private void checkCode(Integer code, String msg) {
        if (code != null && code != 200 && code != 0) {
            log.error("⚠️ [AliExpress API] Business Error | Code: {}, Msg: {}", code, msg);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "AliExpress: " + msg);
        }
    }

    private void logSampleProduct(AliSearchRawResponse response, long latency) {
        List<AliSearchRawItem> products = response.getProducts();
        if (!products.isEmpty()) {
            try {
                String sample = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(products.get(0));
                log.info("📥 [AliExpress API] 수신 성공 | Latency: {}ms | Count: {} | Sample:\n{}",
                        latency, products.size(), sample);
            } catch (JsonProcessingException ignored) {}
        }
    }
}