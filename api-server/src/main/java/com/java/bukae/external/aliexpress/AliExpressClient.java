package com.java.bukae.external.aliexpress;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.aliexpress.dto.AliCategoryDto;
import com.java.bukae.external.aliexpress.dto.AliCategoryResponse;
import com.java.bukae.product.dto.aliexpress.AliSearchRawResponse;
import com.java.bukae.product.dto.SearchIntent;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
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
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

/**
 * <h2>AliExpress Affiliate API Client</h2>
 * <p>
 * 알리익스프레스 제휴 마케팅 API 연동을 담당하는 인프라 컴포넌트입니다.
 * 서명(Signature) 생성, 파라미터 정렬, 응답 검증 등의 공통 로직을 캡슐화합니다.
 * </p>
 */
@Slf4j
@Component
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

    public AliExpressClient(@Qualifier("apiRestTemplate") RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * <b>[상품 검색 API] (기본 페이지)</b><br>
     * AI가 분석한 검색 의도(Intent)를 기반으로 알리익스프레스 상품을 검색합니다.
     *
     * @param intent         검색 의도 객체 (키워드, 필터, 정렬 조건 포함)
     * @param userTrackingId 사용자 트래킹 ID (수익 배분용)
     * @return AliSearchRawResponse 상품 목록 원본 응답
     */
    @CircuitBreaker(name = "aliexpress")
    public AliSearchRawResponse fetchFromAliApi(SearchIntent intent, String userTrackingId) {
        return fetchFromAliApi(intent, userTrackingId, 1);
    }

    /**
     * <b>[상품 검색 API] (페이지네이션)</b><br>
     *
     * @param intent         검색 의도 객체
     * @param userTrackingId 사용자 트래킹 ID
     * @param pageNo         페이지 번호
     * @return AliSearchRawResponse 상품 목록 원본 응답
     */
    @CircuitBreaker(name = "aliexpress")
    public AliSearchRawResponse fetchFromAliApi(SearchIntent intent, String userTrackingId, int pageNo) {
        String finalTrackingId = StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;

        /*
         * [서명 생성 규칙 준수]
         * 알리익스프레스 API는 파라미터 key의 알파벳 순서대로 정렬하여 서명을 검증하므로,
         * 반드시 TreeMap을 사용하여 순서를 보장해야 합니다.
         */
        TreeMap<String, String> params = createBaseParams(METHOD_QUERY);

        // 1. 키워드 전처리 (내부 공백 제거, 단어 간 공백 유지)
        String searchKeyword = null;
        if (intent.keywords() != null && !intent.keywords().isEmpty()) {
            searchKeyword = intent.keywords().stream()
                    .filter(StringUtils::hasText)
                    .map(k -> k.replace(" ", ""))
                    .collect(java.util.stream.Collectors.joining(" "));
        }

        if (!StringUtils.hasText(searchKeyword)) {
            searchKeyword = intent.koreanKeyword(); // Fallback
        }
        params.put("keywords", searchKeyword);

        // 2. 검색 품질 최적화 (기본값: 판매량순 정렬)
        params.put("sort", null != intent.sort() ? intent.sort() : "LAST_VOLUME_DESC");
        params.put("ship_to_country", "KR");
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");

        // 3. 페이지네이션 (Max 50)
        params.put("page_size", String.valueOf(intent.pageSize() != null ? Math.min(intent.pageSize(), 50) : 20));
        params.put("page_no", String.valueOf(pageNo));
        params.put("tracking_id", finalTrackingId);

        // 4. 가격 필터 (Optional)
        if (intent.minPrice() != null)
            params.put("min_sale_price", String.valueOf(intent.minPrice()));
        if (intent.maxPrice() != null)
            params.put("max_sale_price", String.valueOf(intent.maxPrice()));

        // 5. 카테고리 필터 (RAG 분석 결과 적용)
        if (intent.aliCategoryIds() != null && !intent.aliCategoryIds().isEmpty()) {
            String catIds = intent.aliCategoryIds().stream()
                    .map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(","));
            params.put("category_ids", catIds);
            log.debug("🔎 [Ali Filtering] Category IDs Applied: {}", catIds);
        }

        // 6. 응답 필드 지정 (최소화하여 성능 확보)
        params.put("fields",
                "product_id,product_title,product_main_image_url,product_small_image_urls,target_sale_price," +
                        "target_original_price,target_sale_price_currency,discount,promotion_link,evaluate_rate," +
                        "shop_name,shop_url,first_level_category_name,second_level_category_name,lastest_volume,commission_rate");

        return execute(params, AliSearchRawResponse.class);
    }

    /**
     * <b>[카테고리 조회 API]</b><br>
     * 카테고리 트리 구조 동기화를 위해 사용됩니다.
     *
     * @return 전체 카테고리 목록
     */
    @CircuitBreaker(name = "aliexpress")
    public List<AliCategoryDto> fetchCategories() {
        TreeMap<String, String> params = createBaseParams("aliexpress.affiliate.category.get");

        AliCategoryResponse response = execute(params, AliCategoryResponse.class);
        if (response != null && response.getResp_result() != null
                && response.getResp_result().getResult() != null
                && response.getResp_result().getResult().getCategories() != null) {
            return response.getResp_result().getResult().getCategories().getCategory();
        }
        return Collections.emptyList();
    }

    // =========================================================================================
    // Internal Methods
    // =========================================================================================

    private <T> T execute(TreeMap<String, String> params, Class<T> responseType) {
        // 서명 생성 (마지막 단계)
        params.put("sign", generateSignature(params));
        URI requestUri = buildRequestUri(params);

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.debug("📡 [Ali API] Request: {}", requestUri); // Debug 레벨로 조정하여 운영 로그 노이즈 감소

            String rawJsonResponse = restTemplate.getForObject(Objects.requireNonNull(requestUri), String.class);
            stopWatch.stop();

            if (!StringUtils.hasText(rawJsonResponse)) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 API 응답이 비어있습니다.");
            }

            // [Head Sampling] 응답 구조 파악용 샘플 로깅 (운영 트러블슈팅용)
            logResponseHead(rawJsonResponse);

            T response = objectMapper.readValue(rawJsonResponse, responseType);
            validateResponseStatus(response);

            log.info("✅ [알리 API] 요청 성공 (소요시간: {}ms)", stopWatch.getTotalTimeMillis());
            return response;

        } catch (Exception e) {
            log.error("❌ [알리 API] 요청 실패 - 메시지: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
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
        // key+value 형태로 이어붙임 (구분자 없음) - 알리익스프레스 공식 스펙
        StringBuilder query = new StringBuilder();
        params.forEach((k, v) -> {
            if (StringUtils.hasText(v))
                query.append(k).append(v);
        });
        try {
            Mac mac = Mac.getInstance(SIGN_ALGORITHM);
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), SIGN_ALGORITHM));
            byte[] bytes = mac.doFinal(query.toString().getBytes(StandardCharsets.UTF_8));

            // Hex encoding
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes)
                sb.append(String.format("%02X", b));
            return sb.toString();

        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "서명 생성 중 오류 발생");
        }
    }

    private URI buildRequestUri(TreeMap<String, String> params) {
        MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        params.forEach(queryParams::add);
        return UriComponentsBuilder.fromUriString(API_BASE_URL).queryParams(queryParams).build().encode().toUri();
    }

    /**
     * 응답 데이터의 첫 번째 아이템만 샘플링하여 로깅합니다.
     * 전체 바디를 로깅하면 로그 용량이 과다해지므로 운영 효율을 위해 적용되었습니다.
     */
    private void logResponseHead(String rawJson) {
        try {
            if (!log.isDebugEnabled())
                return; // Debug 모드에서만 상세 로깅

            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode targetNode = null;

            if (root.has("aliexpress_affiliate_product_query_response")) {
                targetNode = root.path("aliexpress_affiliate_product_query_response")
                        .path("resp_result").path("result").path("products").path("product");
            } else if (root.has("aliexpress_affiliate_category_get_response")) {
                targetNode = root.path("aliexpress_affiliate_category_get_response")
                        .path("resp_result").path("result").path("categories").path("category");
            }

            if (targetNode != null && targetNode.isArray() && targetNode.size() > 0) {
                log.debug("📥 [알리 API] 응답 샘플(헤드): {}", targetNode.get(0).toString());
            }
        } catch (Exception e) {
            // 로깅 에러는 비즈니스 로직에 영향을 주지 않아야 함
        }
    }

    private void validateResponseStatus(Object response) {
        Integer respCode = null;
        String respMsg = "Unknown Error";

        if (response instanceof AliSearchRawResponse res) {
            respCode = res.getRespCode();
            respMsg = res.getRespMsg();
        } else if (response instanceof AliCategoryResponse res) {
            if (res.getResp_result() != null) {
                respCode = res.getResp_result().getResp_code();
                respMsg = res.getResp_result().getResp_msg();
            }
        }

        // 성공 코드: 200
        if (respCode != null && respCode != 200) {
            log.error("⛔ [알리 API 오류] 코드: {}, 메시지: {}", respCode, respMsg);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, respMsg);
        }
    }
}
