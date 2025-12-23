package com.java.bukae.product.infrastructure.aliexpress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliSearchRawItem;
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
import java.util.List;
import java.util.TreeMap;

/**
 * <h2>알리익스프레스 제휴 API 클라이언트</h2>
 * <p>
 * 외부 API 와의 통신을 담당하며, 보안 서명 생성 및 응답 데이터 샘플 로깅을 수행합니다.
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
     * 알리익스프레스 상품 검색 API 호출
     */
    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice, String userTrackingId, Integer pageSize) {
        String finalTrackingId = (userTrackingId != null && !userTrackingId.isBlank())
                ? userTrackingId : defaultTrackingId;

        // 실무 방어 로직: 최소 1개 ~ 최대 50개 제한
        int finalPageSize = (pageSize != null && pageSize > 0) ? Math.min(pageSize, 50) : 20;

        // 1. 요청 파라미터 구성 (정렬을 위해 TreeMap 사용)
        TreeMap<String, String> params = new TreeMap<>();
        params.put("app_key", appKey);
        params.put("method", METHOD_QUERY);
        params.put("timestamp", String.valueOf(Instant.now().toEpochMilli()));
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "sha256");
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

        // 2. 보안 서명(Signature) 생성
        params.put("sign", generateSignature(params));

        // 3. 호출 URL 빌드
        URI finalUri = UriComponentsBuilder.fromUriString(API_BASE_URL)
                .queryParam("method", METHOD_QUERY)
                .build().toUri(); // Base URL 구성

        // 상세 파라미터 추가 빌드
        UriComponentsBuilder detailBuilder = UriComponentsBuilder.fromUri(finalUri);
        params.forEach((k, v) -> { if (!k.equals("method")) detailBuilder.queryParam(k, v); });
        URI requestUri = detailBuilder.build().encode().toUri();

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        try {
            log.info("📡 [알리 API] 호출 시작 | 키워드: [{}], 트래킹 ID: [{}], 요청수: [{}건]",
                    keyword, finalTrackingId, finalPageSize);

            // 4. API 실행 (Raw String 으로 수신)
            String rawJsonResponse = restTemplate.getForObject(requestUri, String.class);
            stopWatch.stop();

            if (rawJsonResponse == null || rawJsonResponse.isBlank()) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 서버로부터 빈 응답을 받았습니다.");
            }

            // 5. JSON 파싱
            AliSearchRawResponse response = objectMapper.readValue(rawJsonResponse, AliSearchRawResponse.class);

            // 🔍 [QA/QC] 데이터 샘플링 로그 출력 (첫 번째 상품만)
            logSampleProduct(response, stopWatch.getTotalTimeMillis());

            // 6. 비즈니스 에러 검증 (응답 코드 확인)
            validateBusinessResponse(response);

            return response;

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("❌ [알리 API] 통신 혹은 파싱 중 치명적 오류 발생: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 API 처리 중 장애가 발생했습니다.");
        }
    }

    /**
     * 수신된 상품 리스트 중 첫 번째 아이템만 추출하여 로그로 남깁니다.
     */
    private void logSampleProduct(AliSearchRawResponse response, long latency) {
        try {
            List<AliSearchRawItem> products = response.getProducts();
            int totalCount = products.size();

            if (totalCount > 0) {
                AliSearchRawItem sample = products.get(0);
                // JSON 을 보기 좋게 들여쓰기하여 변환
                String prettySample = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(sample);

                log.info("📥 [알리 API] 수신 완료 | 소요 시간: {}ms | 수신 상품 수: {}건", latency, totalCount);
                log.info("📦 [알리 API] 첫 번째 상품 데이터 샘플:\n{}", prettySample);
            } else {
                log.warn("📥 [알리 API] 수신 완료 | 소요 시간: {}ms | 검색 결과가 없습니다 (0건)", latency);
            }
        } catch (Exception e) {
            log.warn("⚠️ [알리 API] 샘플 로그 생성 중 오류가 발생했으나 프로세스는 계속 진행합니다.");
        }
    }

    /**
     * 알리익스프레스 내부 비즈니스 응답 코드 검증
     */
    private void validateBusinessResponse(AliSearchRawResponse response) {
        Integer code = response.getRespCode();
        if (code != null && code != 200 && code != 0) {
            String errorMsg = response.getRespMsg();
            log.error("⚠️ [알리 API] 비즈니스 로직 에러 발생 | 코드: {}, 메시지: {}", code, errorMsg);

            if (code == 402) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "알리 트래킹 ID(Tracking ID)가 유효하지 않습니다.");
            }
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리 API 에러: " + errorMsg);
        }
    }

    /**
     * API 규격에 따른 서명 생성 (HMAC-SHA256)
     */
    private String generateSignature(TreeMap<String, String> params) {
        StringBuilder query = new StringBuilder();
        params.forEach((k, v) -> {
            if (v != null && !v.isBlank()) query.append(k).append(v);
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
            log.error("❌ [알리 서명] 보안 키 생성 실패");
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }
}