package com.java.bukae.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * <h2>Rate Limit 정책 설정</h2>
 * <p>
 * Bucket4j를 사용하여 애플리케이션 레벨의 처리율 제한 정책을 정의합니다.
 * </p>
 */
@Configuration
public class RateLimitConfig {

    private static final int CAPACITY = 20; // 버킷 용량 (최대 허용 요청 수)
    private static final int REFILL_TOKENS = 20; // 충전 토큰 수
    private static final Duration REFILL_DURATION = Duration.ofSeconds(1); // 충전 주기

    /**
     * 표준 Rate Limit 버킷을 생성합니다.
     * 정책: IP당 초당 20회 요청 허용 (Token Bucket 알고리즘)
     *
     * @return 설정된 Bucket
     */
    public Bucket resolveBucket() {
        Bandwidth limit = Bandwidth.builder()
                .capacity(CAPACITY)
                .refillGreedy(REFILL_TOKENS, REFILL_DURATION)
                .build();
        return Bucket.builder()
                .addLimit(limit)
                .build();
    }

    /**
     * [Outbound] 쿠팡 파트너스 API 전용 Rate Limiter
     * 정책: 1분당 45회 (API 허용량 50회 - 안전마진 5회)
     */
    @Bean
    public Bucket coupangRateLimiterBucket() {
        Bandwidth limit = Bandwidth.builder()
                .capacity(45)
                .refillGreedy(45, Duration.ofMinutes(1))
                .build();
        return Bucket.builder()
                .addLimit(limit)
                .build();
    }
}
