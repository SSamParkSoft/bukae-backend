package com.java.bukae.project.mcp;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/** 네 읽기 도구/연결이 공유하는 프로세스 단위 pilot 한도. 여러 인스턴스의 합산 한도는 아니다. */
public final class McpReadLimits {
    private final Cache<UUID, Bucket> users = Caffeine.newBuilder()
            .maximumSize(1000).expireAfterAccess(Duration.ofMinutes(1)).build();
    private final Semaphore callbacks = new Semaphore(4);

    <T> T execute(UUID userId, Supplier<T> callback) {
        Bucket bucket = users.get(userId, ignored -> Bucket.builder().addLimit(Bandwidth.builder()
                .capacity(60).refillGreedy(60, Duration.ofMinutes(1)).build()).build());
        if (!bucket.tryConsume(1)) throw new Rejected("RATE_LIMITED");
        if (!callbacks.tryAcquire()) throw new Rejected("BUSY");
        try {
            // Servlet async 요청 수는 실제 조회 수와 다르다. SDK가 다른 스레드에서 호출해도
            // 동기 서비스 callback이 끝날 때까지 permit을 보유하고 모든 예외에서 반환한다.
            return callback.get();
        } finally {
            callbacks.release();
        }
    }

    static final class Rejected extends RuntimeException {
        private final String code;
        private Rejected(String code) { this.code = code; }
        String code() { return code; }
    }
}
