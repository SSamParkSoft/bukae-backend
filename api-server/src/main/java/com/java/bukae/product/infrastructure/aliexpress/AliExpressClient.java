package com.java.bukae.product.infrastructure.aliexpress;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.AliSearchRawResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * <h2>AliExpress Affiliate API 저수준 클라이언트 (Debug Enhanced)</h2>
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

    @Value("${aliexpress.tracking-id:default_tracking_id}") // ⭐️ 필수 파라미터 체크 필요
    private String trackingId;

    private static final String API_BASE_URL = "https://gw.api.alibaba.com/openapi/param2/1/aliexpress.open";
    private static final String METHOD_QUERY = "aliexpress.affiliate.product.query";

    public AliSearchRawResponse fetchFromAliApi(String keyword, Integer maxPrice) {
        log.info("📡 [AliExpress API] 호출 준비: 키워드=[{}], 최대가격=[{}]", keyword, maxPrice);
        long startTime = System.currentTimeMillis();

        // 1. 파라미터 구성 (서명 및 요청용)
        Map<String, String> params = new HashMap<>();
        params.put("app_key", appKey);
        params.put("method", METHOD_QUERY);
        params.put("timestamp", getCurrentTimestamp());
        params.put("format", "json");
        params.put("v", "2.0");
        params.put("sign_method", "md5");

        // 비즈니스 파라미터
        params.put("keywords", keyword);
        params.put("target_currency", "KRW");
        params.put("target_language", "KO");
        params.put("ship_to_country", "KR");
        params.put("tracking_id", trackingId); // ⭐️ 많은 제휴 API 에서 필수임
        params.put("page_size", "20");

        if (maxPrice != null) {
            params.put("max_sale_price", String.valueOf(maxPrice));
        }

        // 2. 보안 서명(Signature) 생성 및 디버깅 로그
        String signature = generateSignatureWithLog(params);
        params.put("sign", signature);

        // 3. URI 빌드 (중복 인코딩 방지를 위해 URI 객체 직접 생성)
        // 알리 param2 규격에 따라 경로 끝에 appKey가 붙는 경우가 많으므로 확인 필요 (일단 기존 유지)
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(API_BASE_URL + "/" + METHOD_QUERY);
        params.forEach(builder::queryParam);
        URI finalUri = builder.build().encode().toUri();

        log.info("🔗 [AliExpress API] 최종 요청 URI: {}", finalUri);

        try {
            AliSearchRawResponse response = restTemplate.getForObject(finalUri, AliSearchRawResponse.class);

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ [AliExpress API] 호출 성공! 소요시간: {}ms, 결과데이터 존재여부: {}",
                    duration, (response != null && response.getProducts() != null));

            return response;

        } catch (HttpStatusCodeException e) {
            // 400 Bad Request 시 알리 서버가 뱉는 구체적인 에러 바디를 확인하기 위함
            log.error("❌ [AliExpress API] HTTP 에러 발생!");
            log.error("   - 상태코드: {}", e.getStatusCode());
            log.error("   - 응답본문(Body): {}", e.getResponseBodyAsString());

            if (e.getStatusCode() == HttpStatus.BAD_REQUEST) {
                log.error("   💡 Tip: 파라미터 명칭, 타입, 혹은 서명(sign) 생성 로직을 재점검하세요.");
            }
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "알리익스프레스 서버가 요청을 거절했습니다(400).");
        } catch (Exception e) {
            log.error("❌ [AliExpress API] 알 수 없는 통신 예외: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR);
        }
    }

    /**
     * 서명 생성 과정을 로그로 상세히 남기는 메서드
     */
    private String generateSignatureWithLog(Map<String, String> params) {
        TreeMap<String, String> sortedParams = new TreeMap<>(params);

        // 1. 결합 전 파라미터 리스트 로깅 (디버깅용)
        String paramString = sortedParams.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(", "));
        log.debug("🛠 [Signature] 정렬된 파라미터: [{}]", paramString);

        // 2. Base String 생성
        StringBuilder sb = new StringBuilder(appSecret);
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                sb.append(entry.getKey()).append(entry.getValue());
            }
        }
        sb.append(appSecret);

        String baseString = sb.toString();
        log.debug("🛠 [Signature] 해싱 전 BaseString: [{}]", baseString);

        // 3. MD5 해싱
        String sign = md5Hex(baseString).toUpperCase();
        log.debug("🛠 [Signature] 생성된 Sign: [{}]", sign);

        return sign;
    }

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
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
    }

    private String getCurrentTimestamp() {
        // 알리는 간혹 밀리초 단위를 요구하거나 공백 대신 다른 구분자를 쓸 때가 있음
        // 현재는 표준 가이드인 yyyy-MM-dd HH:mm:ss 유지
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}