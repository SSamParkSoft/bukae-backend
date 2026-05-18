package com.java.bukae.observability.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TelemetryPayloadSanitizerTest {

    private final TelemetryPayloadSanitizer sanitizer = new TelemetryPayloadSanitizer();

    @Test
    void sanitize_shouldMaskSensitiveKeysAndOmitArrays() {
        Map<String, Object> sanitized = sanitizer.sanitize(Map.of(
                "prompt", "system prompt",
                "token", "secret-token",
                "source_domain", "youtube.com",
                "nested", Map.of("api_key", "secret", "safe", "value"),
                "items", java.util.List.of("a", "b")
        ));

        assertThat(sanitized).containsEntry("prompt", "***");
        assertThat(sanitized).containsEntry("token", "***");
        assertThat(sanitized).containsEntry("source_domain", "youtube.com");
        assertThat((Map<String, Object>) sanitized.get("nested")).containsEntry("api_key", "***");
        assertThat(sanitized).containsEntry("items", "[array omitted]");
    }
}
