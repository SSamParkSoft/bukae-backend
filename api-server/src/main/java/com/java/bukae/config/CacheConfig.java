package com.java.bukae.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * [로컬 캐시 설정 (Caffeine Cache)]
 * <p>
 * 반복적이고 변경 빈도가 낮은 데이터 조회(예: 사용자 프로필, 카테고리) 성능을 높이기 위해
 * In-Memory Caching을 적용합니다.
 * </p>
 */
@Configuration
@EnableCaching
public class CacheConfig {

    /**
     * 캐시 매니저 (Caffeine 기반)
     * <ul>
     * <li><b>TTL:</b> 10분 (사용자 정보가 자주 바뀌지 않음)</li>
     * <li><b>Max Size:</b> 10,000 (OOM 방지)</li>
     * </ul>
     */
    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager();

        // 기본 캐시 설정
        cacheManager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(10, TimeUnit.MINUTES)
                .maximumSize(10000)
                .recordStats()); // 모니터링을 위해 통계 활성화

        return cacheManager;
    }
}
