package com.java.bukae.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.beans.factory.annotation.Value;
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

    private final int capacity;
    private final int refillTokensPerSecond;
    private static final Duration REFILL_DURATION = Duration.ofSeconds(1); // 충전 주기

    public RateLimitConfig(
            @Value("${app.rate-limit.capacity:20}") int capacity,
            @Value("${app.rate-limit.refill-tokens-per-second:20}") int refillTokensPerSecond
    ) {
        if (capacity < 1 || capacity > 10000 || refillTokensPerSecond < 1 || refillTokensPerSecond > 10000) {
            throw new IllegalArgumentException("Rate limit capacity and refill tokens per second must be between 1 and 10000");
        }
        this.capacity = capacity;
        this.refillTokensPerSecond = refillTokensPerSecond;
    }

    /**
     * 표준 Rate Limit 버킷을 생성합니다.
     * 기본 정책: IP당 초당 20회 요청 허용 (Token Bucket 알고리즘)
     *
     * @return 설정된 Bucket
     */
    public Bucket resolveBucket() {
        Bandwidth limit = Bandwidth.builder()
                .capacity(capacity)
                .refillGreedy(refillTokensPerSecond, REFILL_DURATION)
                .build();
        return Bucket.builder()
                .addLimit(limit)
                .build();
    }
}
