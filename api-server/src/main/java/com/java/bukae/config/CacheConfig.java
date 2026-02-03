package com.java.bukae.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * <h2>[로컬 캐시 설정]</h2>
 * <p>
 * Caffeine 라이브러리를 사용한 In-Memory Caching 설정입니다.<br>
 * 데이터 변경 빈도가 낮고 조회 빈도가 높은 데이터(사용자 정보, 검색 결과 등)의 응답 속도를 개선합니다.
 * </p>
 */
@Configuration
@EnableCaching
public class CacheConfig {

    /**
     * <h3>캐시 매니저 (Caffeine + Logging)</h3>
     * <p>
     * 각 캐시 영역별로 서로 다른 TTL(Time-To-Live)을 적용하기 위해 {@link SimpleCacheManager}를 사용합니다.
     * 모든 캐시는 {@link CacheLoggingWrapper}로 래핑되어 Hit/Miss 로그를 남깁니다.
     * </p>
     * <ul>
     * <li><b>users:</b> TTL 10분 (사용자 정보)</li>
     * <li><b>groundingSearch:</b> TTL 20분 (Grounding 검색 결과)</li>
     * </ul>
     */
    @Bean
    public CacheManager cacheManager() {
        SimpleCacheManager cacheManager = new SimpleCacheManager();

        cacheManager.setCaches(List.of(
                buildCache("users", 10),
                buildCache("groundingSearch", 20)));

        return cacheManager;
    }

    /**
     * Caffeine Cache 생성 및 로깅 래퍼 적용
     *
     * @param name    캐시 이름
     * @param minutes 만료 시간 (분 단위)
     * @return 로깅 기능이 추가된 Cache 객체
     */
    private CacheLoggingWrapper buildCache(String name, int minutes) {
        com.github.benmanes.caffeine.cache.Cache<Object, Object> caffeine = Caffeine.newBuilder()
                .expireAfterWrite(minutes, TimeUnit.MINUTES)
                .maximumSize(10000)
                .recordStats()
                .build();

        return new CacheLoggingWrapper(new CaffeineCache(name, caffeine));
    }
}
