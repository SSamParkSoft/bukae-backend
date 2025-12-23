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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * <h2>AliExpress Affiliate API 저수준 클라이언트</h2>
 * <p>
 * 알리익스프레스 Open Platform 규격에 따라 보안 서명(Signature)을 생성하고
 * 실제 HTTP 통신을 수행하여 검색 데이터를 수신하는 인프라 계층 클래스입니다.
 * </p>
 *
 * <h3>🛠 주요 설계 포인트</h3>
 * <ul>
 * <li><b>Security:</b> MD5 해싱 기반의 Signature 알고리즘 구현으로 외부 API 보안 규격 준수</li>
 * <li><b>Robustness:</b> 네트워크 타임아웃 및 API 장애 시 {@link BusinessException}을 통한 일원화된 에러 핸들링</li>
 * <li><b>Transparency:</b> 이모지 기반 로깅을 통해 운영 환경에서 API 호출 상태 직관적 파악</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressClient {

    private final RestTemplate restTemplate;

    @Value("${aliexpress.app-key}")
    private String appKey;

    @Value("${aliexpress.app-secret}")
    private String appSecret;

    // 알리익스프레스 Open API 기본 엔드포인트
    private static final String API_BASE_URL = "https://gw.api.alibaba.com/openapi/param2/1/aliexpress.open";

    // 키워드 검색 전용 메서드 명
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";

    /**
     * <h2>키워드 기반 상품 검색 (Search)</h2>
     * <p>사용자의 검색어와 가격 제한을 바탕으로 알리익스프레스 제휴 상품 목록을 조회합니다.</p>
     *
     * @param keyword  검색 핵심 키워드
     * @param maxPrice 최대 판매 가격 (필터링용)
     * @return {@link AliSearchRawResponse} 알리익스프레스 검색 API 전용 응답 객체
     */
    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice) {
        log.info("📡 [AliExpress API] 상품 검색 요청 시작: 키워드=[{}], 최대가격=[{}]", keyword, maxPrice);
        long startTime = System.currentTimeMillis();

        // 1. 공통 및 비즈니스 파라미터 구성
        Map<String, String> params = new HashMap<>();
        params.put("app_key", appKey);
        params.put("method", METHOD_QUERY);
        params.put("timestamp", getCurrentTimestamp());
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "md5");

        // 2. 검색 상세 파라미터 설정
        params.put("keywords", keyword);
        params.put("target_currency", "KRW"); // 한국 사용자 대상이므로 KRW 고정
        params.put("target_language", "KO");   // 한국어 응답 요청
        params.put("ship_to_country", "KR");   // 한국 배송 가능 상품 필터링

        if (maxPrice != null) {
            params.put("max_sale_price", String.valueOf(maxPrice));
        }

        // 3. 보안 서명(Signature) 생성 및 추가
        String signature = generateSignature(params);
        params.put("sign", signature);

        // 4. URI 빌드 (RestTemplate 용)
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(API_BASE_URL + "/" + METHOD_QUERY);
        params.forEach(builder::queryParam);

        try {
            log.debug("🔗 [AliExpress API] 최종 요청 URL: {}", builder.toUriString());

            AliSearchRawResponse response = restTemplate.getForObject(builder.build().toUri(), AliSearchRawResponse.class);

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ [AliExpress API] 검색 호출 성공: 소요시간=[{}ms]", duration);

            return response;

        } catch (Exception e) {
            log.error("❌ [AliExpress API] 통신 중 예외 발생: 사유=[{}], 메시지=[{}]", e.getClass().getSimpleName(), e.getMessage());
            // 외부 API 장애는 공통 에러 코드인 EXTERNAL_API_ERROR로 처리
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리익스프레스 상품 정보를 가져오는 중 서버 통신 오류가 발생했습니다.");
        }
    }

    /**
     * 인기 상품(Trending) 조회 호출 (검색 API 재활용)
     */
    public AliSearchRawResponse fetchTrendingProducts() {
        log.info("🔥 [AliExpress API] 인기 상품(Trending) 조회 요청");
        return fetchFromAliApi("Top Sellers", null);
    }

    // ========================================================================
    // Private Helper Methods (Security & Utility)
    // ========================================================================

    /**
     * [보안] AliExpress Open Platform 서명 생성 로직
     * 1. 파라미터를 키값 사전순으로 정렬
     * 2. AppSecret + (Key+Value 조합들) + AppSecret 구조로 문자열 결합
     * 3. MD5 해싱 후 대문자 변환
     */
    private String generateSignature(Map<String, String> params) {
        // TreeMap을 사용하여 키값 기준 자동 오름차순 정렬 수행
        TreeMap<String, String> sortedParams = new TreeMap<>(params);

        StringBuilder sb = new StringBuilder(appSecret);
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                sb.append(entry.getKey()).append(entry.getValue());
            }
        }
        sb.append(appSecret);

        return md5Hex(sb.toString()).toUpperCase();
    }

    /**
     * MD5 해시 생성 유틸리티
     */
    private String md5Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            log.error("🚨 [Critical] MD5 알고리즘 로드 실패");
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "암호화 알고리즘 설정을 확인하십시오.");
        }
    }

    /**
     * API 요구 규격에 맞는 타임스탬프 생성 (yyyy-MM-dd HH:mm:ss)
     */
    private String getCurrentTimestamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}