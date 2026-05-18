package com.java.bukae.observability.service;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class TelemetryPayloadSanitizer {

    private static final String MASK = "***";
    private static final int MAX_STRING_LENGTH = 500;
    private static final int MAX_MAP_ENTRIES = 80;
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password",
            "passwd",
            "pwd",
            "token",
            "access_token",
            "refresh_token",
            "authorization",
            "cookie",
            "set_cookie",
            "secret",
            "client_secret",
            "api_key",
            "service_role_key",
            "supabase_key",
            "gemini_api_key",
            "google_api_key",
            "prompt",
            "system_prompt",
            "raw_prompt",
            "raw_output",
            "raw_payload",
            "request_body",
            "response_body"
    );

    public Map<String, Object> sanitize(Map<String, Object> payload) {
        Map<String, Object> sanitized = new LinkedHashMap<>();
        if (payload == null || payload.isEmpty()) {
            return sanitized;
        }

        int count = 0;
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            if (count >= MAX_MAP_ENTRIES) {
                sanitized.put("_truncated", true);
                break;
            }
            String key = safeKey(entry.getKey());
            sanitized.put(key, sanitizeValue(key, entry.getValue()));
            count++;
        }
        return sanitized;
    }

    private Object sanitizeValue(String key, Object value) {
        if (isSensitiveKey(key)) {
            return MASK;
        }
        if (value instanceof Map<?, ?> mapValue) {
            Map<String, Object> nested = new LinkedHashMap<>();
            int count = 0;
            for (Map.Entry<?, ?> nestedEntry : mapValue.entrySet()) {
                if (count >= MAX_MAP_ENTRIES) {
                    nested.put("_truncated", true);
                    break;
                }
                String nestedKey = safeKey(String.valueOf(nestedEntry.getKey()));
                nested.put(nestedKey, sanitizeValue(nestedKey, nestedEntry.getValue()));
                count++;
            }
            return nested;
        }
        if (value instanceof Iterable<?> iterable) {
            return "[array omitted]";
        }
        if (value instanceof String stringValue) {
            return sanitizeString(stringValue);
        }
        if (value instanceof Number || value instanceof Boolean || value == null) {
            return value;
        }
        return sanitizeString(String.valueOf(value));
    }

    private String safeKey(String key) {
        if (!StringUtils.hasText(key)) {
            return "unknown";
        }
        return key.trim();
    }

    private String sanitizeString(String value) {
        if (!StringUtils.hasText(value)) {
            return value;
        }
        String cleaned = value.replace('\n', ' ').replace('\r', ' ').trim();
        if (cleaned.length() <= MAX_STRING_LENGTH) {
            return cleaned;
        }
        return cleaned.substring(0, MAX_STRING_LENGTH) + "...(truncated)";
    }

    private boolean isSensitiveKey(String key) {
        return SENSITIVE_KEYS.contains(normalizeKey(key));
    }

    private String normalizeKey(String key) {
        if (!StringUtils.hasText(key)) {
            return "";
        }
        return key.trim().replaceAll("[^A-Za-z0-9_]", "_").toLowerCase(Locale.ROOT);
    }
}
