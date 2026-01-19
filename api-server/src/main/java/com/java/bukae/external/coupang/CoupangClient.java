package com.java.bukae.external.coupang;

import com.java.bukae.affiliate.dto.CoupangReportDto;
import com.java.bukae.affiliate.entity.CoupangReportType;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.coupang.dto.CoupangDeeplinkRequest;
import com.java.bukae.external.coupang.dto.CoupangDeeplinkResponse;
import com.java.bukae.product.dto.coupang.CoupangSearchRawResponse;
import io.github.bucket4j.Bucket;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * <h2>쿠팡 파트너스 API 인프라 클라이언트</h2>
 * <p>
 * 외부 연동 시 가장 큰 리스크는 '타임아웃'과 '상대 측 응답 지연'입니다.
 * 이 클라이언트는 "apiRestTemplate" (3초 타임아웃)을 사용하여 빠른 실패(Fail-Fast)를 보장합니다.
 * </p>
 */
@Slf4j
@Component
public class CoupangClient {

    private final RestTemplate restTemplate;
    private final Bucket bucket; // Local Rate Limiter

    @Value("${coupang.api.access-key}")
    private String accessKey;
    @Value("${coupang.api.secret-key}")
    private String secretKey;

    private static final String DOMAIN = "https://api-gateway.coupang.com";
    private static final String SEARCH_PATH = "/v2/providers/affiliate_open_api/apis/openapi/v1/products/search";
    private static final String DEEPLINK_PATH = "/v2/providers/affiliate_open_api/apis/openapi/v1/deeplink";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    // SimpleDateFormat의 스레드 안전성 문제를 해결하기 위해 DateTimeFormatter 사용 (성능 및 안정성)
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyMMdd'T'HHmmss'Z'")
            .withZone(ZoneId.of("UTC"));

    // 생성자 주입 (Qualifier 명시)
    public CoupangClient(@Qualifier("apiRestTemplate") RestTemplate restTemplate,
            @Qualifier("coupangRateLimiterBucket") Bucket bucket) {
        this.restTemplate = restTemplate;
        this.bucket = bucket;
    }

    /**
     * <b>[상품 검색 API]</b><br>
     * 쿠팡 파트너스 검색 API를 호출하여 상품 데이터를 조회합니다.
     *
     * @param keyword 검색할 키워드 (필수)
     * @param limit   조회할 상품 개수 (기본값 10, 최대 10 제한)
     * @param subId   트래킹을 위한 서브 ID (선택)
     * @return CoupangSearchRawResponse 원본 응답 객체
     * @throws BusinessException 외부 API 장애 또는 제한 초과 시
     */
    @CircuitBreaker(name = "coupang")
    public CoupangSearchRawResponse search(String keyword, Integer limit, String subId) {
        // [Revert] 표준 UriComponentsBuilder 사용 (공백 -> %20)
        // SubId 제거 등 요청 단순화하여 원인 격리
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(DOMAIN + SEARCH_PATH)
                .queryParam("keyword", keyword)
                .queryParam("limit", limit != null ? Math.min(limit, 10) : 10);

        if (StringUtils.hasText(subId))
            builder.queryParam("subId", subId);

        return callApi(builder.build().encode(Objects.requireNonNull(StandardCharsets.UTF_8)).toUri(),
                HttpMethod.GET, null, new ParameterizedTypeReference<CoupangSearchRawResponse>() {
                });
    }

    /**
     * <b>[리포트 조회 API]</b><br>
     * 날짜별 클릭수, 구매수, 수익 등의 실적 리포트를 조회합니다.
     * <p>
     * Note: 쿠팡 리포트 데이터는 실시간이 아니며, 보통 익일 업데이트됩니다.
     * </p>
     *
     * @param type    리포트 종류 (클릭, 주문, 취소 등)
     * @param request 조회 기간 및 페이징 정보
     * @param typeRef 제네릭 응답 타입 참조
     * @return ResponseWrapper&lt;T&gt; 표준 응답 래퍼
     */
    @CircuitBreaker(name = "coupang")
    public <T> CoupangReportDto.ResponseWrapper<T> fetchReport(
            CoupangReportType type,
            CoupangReportDto.Request request,
            ParameterizedTypeReference<CoupangReportDto.ResponseWrapper<T>> typeRef) {

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(DOMAIN + type.getApiUrlPath())
                .queryParam("startDate", request.getStartDate())
                .queryParam("endDate", request.getEndDate())
                .queryParam("page", request.getPage());

        if (StringUtils.hasText(request.getSubId()))
            builder.queryParam("subId", request.getSubId());

        return callApi(builder.build().encode(Objects.requireNonNull(StandardCharsets.UTF_8)).toUri(),
                HttpMethod.GET, null, typeRef);
    }

    /**
     * <b>[딥링크 생성 API]</b><br>
     * 일반 쿠팡 상품 URL을 파트너스 수익화가 가능한 트래킹 URL로 변환합니다.
     *
     * @param coupangUrls 변환할 원본 쿠팡 URL 리스트 (최대 20개 권장)
     * @param subId       트래킹 서브 ID
     * @return CoupangDeeplinkResponse 변환된 숏링크 및 랜딩 URL 정보
     */
    @CircuitBreaker(name = "coupang")
    public CoupangDeeplinkResponse generateDeeplink(List<String> coupangUrls, String subId) {
        CoupangDeeplinkRequest requestBody = CoupangDeeplinkRequest.builder()
                .coupangUrls(coupangUrls)
                .subId(subId)
                .build();

        URI uri = UriComponentsBuilder.fromUriString(DOMAIN + DEEPLINK_PATH).build().toUri();
        return callApi(uri, HttpMethod.POST, requestBody, new ParameterizedTypeReference<>() {
        });
    }

    /**
     * 공통 API 실행 로직 (GET/POST 통합)
     */
    private <T> T callApi(URI uri, HttpMethod method, Object requestBody, ParameterizedTypeReference<T> typeRef) {
        // [Pre-emptive Rate Limit] 요청 전 토큰 검사
        if (!bucket.tryConsume(1)) {
            log.error("⛔ [Coupang API Limit] 분당 요청 제한 초과 - Self Protection Activated");
            throw new BusinessException(ErrorCode.EXTERNAL_API_LIMIT_EXCEEDED);
        }

        String authHeader = generateSignature(method.name(), uri);

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, authHeader);
        headers.setContentType(MediaType.APPLICATION_JSON);

        try {
            // 운영 환경에서 URL 전체가 아닌 Path와 Query 위주로 남겨 민감 정보 노출을 최소화함
            log.info("📡 [쿠팡 API {} 요청] 경로: {} | 쿼리: {}", method, uri.getPath(), uri.getQuery());

            HttpEntity<Object> entity = new HttpEntity<>(requestBody, headers);

            ResponseEntity<T> response = restTemplate.exchange(
                    Objects.requireNonNull(uri),
                    Objects.requireNonNull(method),
                    entity,
                    Objects.requireNonNull(typeRef));

            T body = response.getBody();
            validateCoupangResponse(body);

            log.info("✅ [쿠팡 API 응답 성공] 경로: {}", uri.getPath());
            return body;

        } catch (Exception e) {
            // 외부 API 장애가 우리 서비스 전체의 락(Lock)이나 리소스 고갈로 이어지지 않도록 예외 처리 철저히 관리
            log.error("❌ [쿠팡 API 통신 장애] 경로: {} | 사유: {}", uri.getPath(), e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * 쿠팡 특유의 rCode 응답 구조 검증
     * HTTP Status가 200이어도 비즈니스 로직상 실패인 경우가 많으므로 반드시 체크 필요
     */
    private void validateCoupangResponse(Object body) {
        if (body == null) {
            log.warn("⚠️ [쿠팡 API 검증 실패] 응답 바디가 비어있음");
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "응답 데이터가 존재하지 않습니다.");
        }

        if (body instanceof CoupangSearchRawResponse raw && !"0".equals(raw.getRCode())) {
            log.error("⚠️ [쿠팡 API 비즈니스 에러] 코드: {} | 메시지: {}", raw.getRCode(), raw.getRMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, raw.getRMessage());
        }

        if (body instanceof CoupangReportDto.ResponseWrapper<?> wrapper && !"0".equals(wrapper.getRCode())) {
            log.error("⚠️ [쿠팡 API 리포트 에러] 코드: {} | 메시지: {}", wrapper.getRCode(), wrapper.getRMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, wrapper.getRMessage());
        }

        if (body instanceof CoupangDeeplinkResponse deeplink && !deeplink.isSuccess()) {
            log.error("⚠️ [쿠팡 API 딥링크 에러] 코드: {} | 메시지: {}", deeplink.getRCode(), deeplink.getRMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, deeplink.getRMessage());
        }
    }

    /**
     * <h2>HMAC Signature 생성기</h2>
     * <p>
     * 쿠팡 가이드라인 준수: {datetime}{method}{path}{query} (물음표 제외)
     * </p>
     */
    private String generateSignature(String method, URI uri) {
        String path = uri.getPath();
        // getRawQuery()는 물음표(?)를 포함하지 않는 인코딩된 쿼리 스트링을 반환함
        String query = uri.getRawQuery();
        String datetime = DATE_FORMATTER.format(ZonedDateTime.now());

        // 공식 문서 규격: datetime + method + path + query (중간에 ? 없음)
        String message = datetime + method + path + (query != null ? query : "");

        try {
            SecretKeySpec signingKey = new SecretKeySpec(secretKey.trim().getBytes(StandardCharsets.UTF_8),
                    HMAC_ALGORITHM);
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(signingKey);

            String signature = HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));

            return String.format("CEA algorithm=%s, access-key=%s, signed-date=%s, signature=%s",
                    HMAC_ALGORITHM, accessKey.trim(), datetime, signature);

        } catch (GeneralSecurityException e) {
            log.error("🚨 [쿠팡 인증 서명 생성 실패] {}", e.getMessage());
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }
}