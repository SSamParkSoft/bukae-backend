package com.java.bukae.product.infrastructure.aliexpress;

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

/**
 * <h2>AliExpress 외부 API 클라이언트</h2>
 *
 * <p>
 * AliExpress Affiliate API 와의 통신을 전담하는 인프라 컴포넌트입니다.
 * </p>
 *
 * <h3>설계 원칙</h3>
 * <ul>
 *   <li>비즈니스 로직과 외부 통신 완전 분리</li>
 *   <li>서명(Signature) 생성은 반드시 정렬된 파라미터 기반</li>
 *   <li>운영 환경에서 장애 분석이 가능하도록 최소한의 핵심 로그만 출력</li>
 *   <li>외부 API 장애가 도메인 로직을 오염시키지 않도록 BusinessException 으로 변환</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressClient {

    /** HTTP 통신 전용 클라이언트 (타임아웃 설정은 AppConfig 에서 관리) */
    private final RestTemplate restTemplate;

    /** JSON 파싱 전용 ObjectMapper */
    private final ObjectMapper objectMapper;

    /** AliExpress Affiliate App Key */
    @Value("${aliexpress.app-key}")
    private String appKey;

    /** AliExpress Affiliate App Secret (서명 생성용) */
    @Value("${aliexpress.app-secret}")
    private String appSecret;

    /** 기본 트래킹 ID (사용자 미지정 시 사용) */
    @Value("${aliexpress.tracking-id:bukae}")
    private String defaultTrackingId;

    private static final String API_BASE_URL = "https://api-sg.aliexpress.com/sync";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";
    private static final String SIGN_ALGORITHM = "HmacSHA256";

    /**
     * AliExpress 상품 검색 API 호출
     *
     * @param keyword        검색 키워드 (필수)
     * @param maxPrice       최대 가격 (선택)
     * @param userTrackingId 사용자 트래킹 ID (선택)
     * @param pageSize       요청 상품 개수 (최대 50 제한)
     * @return AliSearchRawResponse 원본 응답 객체
     */
    public AliSearchRawResponse fetchFromAliApi(
            String keyword,
            Integer maxPrice,
            String userTrackingId,
            Integer pageSize
    ) {
        // 트래킹 ID는 사용자 값이 없으면 기본값 사용
        String finalTrackingId =
                StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;

        // 외부 API 보호를 위해 pageSize 상한 설정
        int finalPageSize =
                (pageSize != null && pageSize > 0) ? Math.min(pageSize, 50) : 20;

        // 서명 생성 규칙상 반드시 정렬된 Map 사용 (TreeMap 필수)
        TreeMap<String, String> params = createBaseParams(METHOD_QUERY);
        params.put("keywords", keyword);
        params.put("page_size", String.valueOf(finalPageSize));
        params.put("page_no", "1");
        params.put("tracking_id", finalTrackingId);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");

        // 상세 상품 정보를 확보하기 위해 fields 명시
        params.put(
                "fields",
                "product_id,product_title,product_main_image_url," +
                        "product_small_image_urls,target_sale_price," +
                        "target_original_price,target_sale_price_currency," +
                        "discount,promotion_link,evaluate_rate," +
                        "shop_name,shop_url,first_level_category_name," +
                        "second_level_category_name,lastest_volume,commission_rate"
        );

        if (maxPrice != null) {
            params.put("max_sale_price", String.valueOf(maxPrice));
        }

        return execute(params, AliSearchRawResponse.class);
    }

    /**
     * 실제 외부 API 호출 및 응답 처리
     */
    private <T> T execute(TreeMap<String, String> params, Class<T> responseType) {
        // 서명은 모든 파라미터가 확정된 이후에 생성
        params.put("sign", generateSignature(params));

        URI requestUri = buildRequestUri(params);

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [Ali API] 호출 시작 | method={}", params.get("method"));

            String rawJsonResponse =
                    restTemplate.getForObject(requestUri, String.class);

            stopWatch.stop();
            log.info("⏱ [Ali API] 응답 시간: {} ms", stopWatch.getTotalTimeMillis());

            if (!StringUtils.hasText(rawJsonResponse)) {
                throw new BusinessException(
                        ErrorCode.EXTERNAL_API_ERROR,
                        "AliExpress API 응답이 비어 있습니다."
                );
            }

            // 운영 환경 디버깅을 위한 첫 번째 상품 샘플 로그
            logCondensedRawJson(rawJsonResponse);

            T response = objectMapper.readValue(rawJsonResponse, responseType);
            validateResponseStatus(response);

            return response;

        } catch (BusinessException e) {
            // 이미 의미 있는 에러로 변환된 경우 그대로 전달
            throw e;

        } catch (Exception e) {
            // 네트워크 / 파싱 / 예기치 못한 오류
            log.error("❌ [Ali API] 통신 또는 파싱 오류", e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * 응답 JSON 중 첫 번째 상품만 샘플로 출력 (운영 로그 과다 방지)
     */
    private void logCondensedRawJson(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode productsNode = root.elements().next()
                    .path("resp_result")
                    .path("result")
                    .path("products")
                    .path("product");

            if (productsNode.isArray() && !productsNode.isEmpty()) {
                log.info(
                        "📥 [Ali API] 수신 완료 | 총 {}건 중 첫 번째 상품 샘플:\n{}",
                        productsNode.size(),
                        objectMapper
                                .writerWithDefaultPrettyPrinter()
                                .writeValueAsString(productsNode.get(0))
                );
            }
        } catch (Exception ignored) {
            // 로그 실패는 기능에 영향을 주지 않음
        }
    }

    /**
     * AliExpress API 공통 파라미터 구성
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
     * AliExpress 서명 생성
     *
     * <p>
     * 모든 파라미터를 key=value 형태로 정렬된 순서로 이어 붙인 후
     * HmacSHA256 알고리즘으로 서명 생성
     * </p>
     */
    private String generateSignature(TreeMap<String, String> params) {
        StringBuilder query = new StringBuilder();
        params.forEach((k, v) -> {
            if (StringUtils.hasText(v)) {
                query.append(k).append(v);
            }
        });

        try {
            SecretKeySpec secretKey =
                    new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), SIGN_ALGORITHM);

            Mac mac = Mac.getInstance(SIGN_ALGORITHM);
            mac.init(secretKey);

            byte[] bytes =
                    mac.doFinal(query.toString().getBytes(StandardCharsets.UTF_8));

            StringBuilder signature = new StringBuilder();
            for (byte b : bytes) {
                signature.append(String.format("%02X", b));
            }

            return signature.toString();

        } catch (Exception e) {
            log.error("❌ [Ali API] 서명 생성 실패", e);
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }

    /**
     * 최종 요청 URI 생성
     */
    private URI buildRequestUri(TreeMap<String, String> params) {
        MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        params.forEach(queryParams::add);

        return UriComponentsBuilder
                .fromUriString(API_BASE_URL)
                .queryParams(queryParams)
                .build()
                .encode()
                .toUri();
    }

    /**
     * AliExpress API 응답 코드 검증
     */
    private void validateResponseStatus(Object response) {
        if (response instanceof AliSearchRawResponse res) {
            if (res.getRespCode() != null &&
                    res.getRespCode() != 200 &&
                    res.getRespCode() != 0) {

                throw new BusinessException(
                        ErrorCode.EXTERNAL_API_ERROR,
                        res.getRespMsg()
                );
            }
        }
    }
}
