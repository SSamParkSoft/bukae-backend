package com.java.bukae.external.aliexpress;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.aliexpress.dto.AliCategoryDto;
import com.java.bukae.external.aliexpress.dto.AliCategoryResponse;
import com.java.bukae.product.dto.AliSearchRawResponse;
import com.java.bukae.product.dto.SearchIntent;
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
 * SearchIntent의 검색 의도를 AliExpress 공식 파라미터로 변환하여 API 통신을 수행합니다.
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

    // 생성자 주입 (Qualifier 적용)
    public AliExpressClient(@Qualifier("apiRestTemplate") RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * AliExpress 상품 검색 API 호출
     * 
     * @param intent         AI가 분석한 검색 의도 객체
     * @param userTrackingId 사용자별 트래킹 ID
     */
    /**
     * AliExpress 상품 검색 API 호출 (Default Page 1)
     */
    public AliSearchRawResponse fetchFromAliApi(SearchIntent intent, String userTrackingId) {
        return fetchFromAliApi(intent, userTrackingId, 1);
    }

    /**
     * AliExpress 상품 검색 API 호출 (Pagination Support)
     * 
     * @param intent         AI가 분석한 검색 의도 객체
     * @param userTrackingId 사용자별 트래킹 ID
     * @param pageNo         조회할 페이지 번호
     */
    public AliSearchRawResponse fetchFromAliApi(SearchIntent intent, String userTrackingId, int pageNo) {
        String finalTrackingId = StringUtils.hasText(userTrackingId) ? userTrackingId : defaultTrackingId;

        // 1. 파라미터 구성 (TreeMap을 사용하여 키 기준 정렬 보장 - 서명 생성 필수 조건)
        TreeMap<String, String> params = createBaseParams(METHOD_QUERY);

        // [전략 변경] User Request: 한국어 키워드 검색 우선 & Keyword Pairs 활용
        String searchKeyword = null;

        if (intent.keywordPairs() != null && !intent.keywordPairs().isEmpty()) {
            searchKeyword = intent.keywordPairs().stream()
                    .map(SearchIntent.KeywordPair::kr)
                    .filter(StringUtils::hasText)
                    .collect(java.util.stream.Collectors.joining(" "));
        }

        if (!StringUtils.hasText(searchKeyword)) {
            searchKeyword = intent.koreanKeyword();
        }

        if (!StringUtils.hasText(searchKeyword) && StringUtils.hasText(intent.englishKeyword())) {
            searchKeyword = intent.englishKeyword(); // Fallback to EN
        }

        if (!StringUtils.hasText(searchKeyword)) {
            searchKeyword = intent.getCombinedKeywords(); // Legacy
        }

        params.put("keywords", searchKeyword);

        // 검색 품질 고도화 파라미터
        // [최적화] 사용자가 명시적으로 최저가를 원한게 아니면, 무조건 '판매량순'으로 정렬하여 저품질 미끼 상품을 제거합니다.
        params.put("sort", null != intent.sort() ? intent.sort() : "LAST_VOLUME_DESC");
        params.put("ship_to_country", "KR"); // 한국 배송 가능 상품
        params.put("target_currency", "KRW");
        params.put("target_language", "KO"); // 응답은 한국어로 받음

        // 페이지네이션 및 식별자
        params.put("page_size", String.valueOf(intent.pageSize() != null ? Math.min(intent.pageSize(), 50) : 20));
        params.put("page_no", String.valueOf(pageNo));
        params.put("tracking_id", finalTrackingId);

        // 가격 필터 (AI가 분석한 결과가 있을 때만 적용하여 자유도 보장)
        // [재수정] Client-Side Filtering 전략 도입으로 인해 Raw Value 전송으로 복귀.
        // API가 필터를 무시하고 Fallback 결과를 줄 경우, Java 단에서 걸러냅니다.
        // (단, maxPrice는 Fallback 유발 가능성이 높아 제외하고 minPrice만 전송하거나, 있는 그대로 전송)
        if (intent.minPrice() != null)
            params.put("min_sale_price", String.valueOf(intent.minPrice()));
        if (intent.maxPrice() != null)
            params.put("max_sale_price", String.valueOf(intent.maxPrice()));

        // [New] Category Filtering
        if (intent.aliCategoryIds() != null && !intent.aliCategoryIds().isEmpty()) {
            String catIds = intent.aliCategoryIds().stream()
                    .map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(","));
            params.put("category_ids", catIds);
            log.info("🔎 [Ali Filtering] Category IDs Applied: {}", catIds);
        }

        // 응답 필드 정의
        params.put("fields",
                "product_id,product_title,product_main_image_url,product_small_image_urls,target_sale_price," +
                        "target_original_price,target_sale_price_currency,discount,promotion_link,evaluate_rate," +
                        "shop_name,shop_url,first_level_category_name,second_level_category_name,lastest_volume,commission_rate");

        return execute(params, AliSearchRawResponse.class);
    }

    private <T> T execute(TreeMap<String, String> params, Class<T> responseType) {
        params.put("sign", generateSignature(params));
        URI requestUri = buildRequestUri(params);
        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [Ali API] 호출 시작 | 키워드: {} | Params: {}", params.get("keywords"), params);
            String rawJsonResponse = restTemplate.getForObject(Objects.requireNonNull(requestUri), String.class);
            stopWatch.stop();

            if (!StringUtils.hasText(rawJsonResponse)) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "Ali API 응답이 비어 있습니다.");
            }

            // [LOGGING] Head Sampling Strategy: 요청자가 데이터 구조 파악을 위해 '단 하나'의 샘플만 확인하길 원합니다.
            logResponseHead(rawJsonResponse);

            T response = objectMapper.readValue(rawJsonResponse, responseType);
            validateResponseStatus(response);

            log.info("⏱ [Ali API] 호출 완료 | 소요시간: {}ms", stopWatch.getTotalTimeMillis());
            return response;
        } catch (Exception e) {
            log.error("❌ [Ali API] 통신 또는 파싱 오류 | 사유: {}", e.getMessage(), e); // Stack trace included
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    // --- 도움 메서드 (서명 생성, URI 빌드 등) ---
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
            if (StringUtils.hasText(v))
                query.append(k).append(v);
        });
        try {
            Mac mac = Mac.getInstance(SIGN_ALGORITHM);
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), SIGN_ALGORITHM));
            byte[] bytes = mac.doFinal(query.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes)
                sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }

    private URI buildRequestUri(TreeMap<String, String> params) {
        MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        params.forEach(queryParams::add);
        return UriComponentsBuilder.fromUriString(API_BASE_URL).queryParams(queryParams).build().encode().toUri();
    }

    private void logResponseHead(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);

            // Case 1: Product Query Response
            JsonNode products = root.path("aliexpress_affiliate_product_query_response")
                    .path("resp_result").path("result").path("products").path("product");

            if (products.isArray() && products.size() > 0) {
                log.info("📥 [Ali API] Response Sample (1st Item): {}", products.get(0).toPrettyString());
                return;
            }

            // Case 2: Category Get Response
            JsonNode categories = root.path("aliexpress_affiliate_category_get_response")
                    .path("resp_result").path("result").path("categories").path("category");

            if (categories.isArray() && categories.size() > 0) {
                log.info("📥 [Ali API] Response Sample (1st Category): {}", categories.get(0).toPrettyString());
                return;
            }
        } catch (Exception e) {
            log.warn("⚠️ [Ali API] 샘플 로깅 실패: {}", e.getMessage());
        }
    }

    private void validateResponseStatus(Object response) {
        if (response instanceof AliSearchRawResponse res && res.getRespCode() != null && res.getRespCode() != 200
                && res.getRespCode() != 0) {
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, res.getRespMsg());
        } else if (response instanceof AliCategoryResponse res) {
            if (res.getResp_result() != null && res.getResp_result().getResp_code() != null
                    && res.getResp_result().getResp_code() != 200) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, res.getResp_result().getResp_msg());
            }
        }
    }

    /**
     * 알리익스프레스 카테고리 정보 조회 (비동기 동기화용)
     * 
     * @param parentId 조회할 상위 카테고리 ID (Root 조회 시 0 또는 null)
     * @return 하위 카테고리 목록 DTO
     */
    public List<AliCategoryDto> fetchCategories(Long parentId) {
        // [수정] 검색 로직과 동일하게 표준 서명(Sign) 방식을 사용하므로 별도의 app_signature 파라미터는 불필요합니다.
        TreeMap<String, String> params = createBaseParams("aliexpress.affiliate.category.get");

        if (parentId != null && parentId > 0) {
            params.put("parent_category_id", String.valueOf(parentId));
        }

        AliCategoryResponse response = execute(params, AliCategoryResponse.class);
        if (response != null && response.getResp_result() != null
                && response.getResp_result().getResult() != null
                && response.getResp_result().getResult().getCategories() != null) {
            return response.getResp_result().getResult().getCategories().getCategory();
        }
        return Collections.emptyList();
    }
}
