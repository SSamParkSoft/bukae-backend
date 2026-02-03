package com.java.bukae.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;

import java.util.concurrent.Callable;

/**
 * <h2>[캐시 로깅 래퍼 (Configuration Wrapper)]</h2>
 * <p>
 * {@link Cache} 인터페이스를 감싸서(Wrapping) 캐시의 <b>적중(Hit) / 미스(Miss) / 저장 / 삭제</b>
 * 이벤트를
 * 상세한 한글 로그로 출력하는 설정 보조 클래스입니다.
 * <br>
 * {@link CacheConfig}에서 각 캐시 매니저를 구성할 때 사용됩니다.
 * </p>
 */
@Slf4j
public class CacheLoggingWrapper implements Cache {

    private final Cache delegate;

    public CacheLoggingWrapper(Cache delegate) {
        this.delegate = delegate;
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public Object getNativeCache() {
        return delegate.getNativeCache();
    }

    /**
     * 캐시 조회 및 적중/미스 로깅
     */
    @Override
    public ValueWrapper get(Object key) {
        ValueWrapper value = delegate.get(key);
        logCacheHitOrMiss(key, value);
        return value;
    }

    @Override
    public <T> T get(Object key, Class<T> type) {
        T value = delegate.get(key, type);
        logCacheHitOrMiss(key, value);
        return value;
    }

    @Override
    public <T> T get(Object key, Callable<T> valueLoader) {
        T value = delegate.get(key, valueLoader);
        logCacheHitOrMiss(key, value);
        return value;
    }

    @Override
    public void put(Object key, Object value) {
        log.debug("💾 [캐시 저장] 저장소: '{}', 키: {}", getName(), key);
        delegate.put(key, value);
    }

    @Override
    public void evict(Object key) {
        log.info("🗑️ [캐시 삭제] 저장소: '{}', 키: {}", getName(), key);
        delegate.evict(key);
    }

    @Override
    public void clear() {
        log.info("🧹 [캐시 초기화] 저장소: '{}' (전체 항목 제거)", getName());
        delegate.clear();
    }

    /**
     * 캐시 적중/미스 로깅 헬퍼 (한글 로그 적용)
     */
    private void logCacheHitOrMiss(Object key, Object value) {
        if (value != null) {
            log.info("⚡ [캐시 적중] 저장소: '{}', 키: {}", getName(), key);
        } else {
            log.debug("💨 [캐시 미스] 저장소: '{}', 키: {}", getName(), key);
        }
    }
}
