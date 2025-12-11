package com.java.bukae.product.util;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Hex;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Slf4j
@Component
public class CoupangSigner {

    @Value("${coupang.api.access-key}")
    private String accessKey;

    @Value("${coupang.api.secret-key}")
    private String secretKey;

    /**
     * 쿠팡 파트너스 API HMAC 서명 헤더 생성
     *
     * @param method HTTP 메서드 (GET, POST 등)
     * @param path   API 경로 (예: /v2/providers/...)
     * @param query  쿼리 스트링 (없으면 null)
     * @return Authorization 헤더 값
     */
    public String generateAuthorizationHeader(String method, String path, String query) {
        try {
            String datetime = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd'T'HHmmss'Z'"));
            String message = datetime + method + path + (query != null ? query : "");

            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signature = Hex.encodeHexString(hmac.doFinal(message.getBytes(StandardCharsets.UTF_8)));

            return String.format("CEA algorithm=HmacSHA256, access-key=%s, signed-date=%s, signature=%s",
                    accessKey, datetime, signature);
        } catch (Exception e) {
            log.error("HMAC 서명 생성 실패: method={}, path={}", method, path, e);
            throw new RuntimeException("쿠팡 API 서명 생성 중 오류 발생", e);
        }
    }
}