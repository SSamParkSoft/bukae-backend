package com.java.bukae.external.gemini.strategy;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class AnalysisContext {
    private final Map<String, Object> attributes = new HashMap<>();

    public AnalysisContext put(String key, Object value) {
        attributes.put(key, value);
        return this;
    }

    @SuppressWarnings("unchecked")
    public <T> Optional<T> get(String key, Class<T> type) {
        Object value = attributes.get(key);
        if (value != null && type.isInstance(value)) {
            return Optional.of((T) value);
        }
        return Optional.empty();
    }

    public static AnalysisContext empty() {
        return new AnalysisContext();
    }
}
