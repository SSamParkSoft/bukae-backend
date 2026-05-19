package com.java.bukae.common.logging;

import org.slf4j.MDC;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Small AutoCloseable helper for temporary MDC fields.
 */
public final class MdcScope implements AutoCloseable {

    private final Map<String, String> previousValues = new LinkedHashMap<>();

    private MdcScope(Map<String, ?> values) {
        values.forEach((key, value) -> {
            if (!StringUtils.hasText(key)) {
                return;
            }
            previousValues.put(key, MDC.get(key));
            if (value == null || !StringUtils.hasText(String.valueOf(value))) {
                MDC.remove(key);
            } else {
                MDC.put(key, String.valueOf(value));
            }
        });
    }

    public static MdcScope put(String key, Object value) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(key, value);
        return new MdcScope(values);
    }

    public static MdcScope putAll(Map<String, ?> values) {
        return new MdcScope(values == null ? Map.of() : values);
    }

    @Override
    public void close() {
        previousValues.forEach((key, previousValue) -> {
            if (previousValue == null) {
                MDC.remove(key);
            } else {
                MDC.put(key, previousValue);
            }
        });
    }
}
