package com.java.bukae.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class WebConfigTest {
    @Test
    void requestLoggingNeverIncludesPayload() {
        Object includePayload = ReflectionTestUtils.getField(new WebConfig().requestLoggingFilter(), "includePayload");
        assertThat(includePayload).isEqualTo(false);
    }
}
