package com.java.bukae.common.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveValueSanitizerTest {
    @Test
    void masksBillingAuthorizationSecrets() {
        String sanitized = SensitiveValueSanitizer.sanitizeRequestPayload(
                "{\"authKey\":\"auth-secret\",\"billingKey\":\"billing-secret\",\"customerKey\":\"customer-secret\"}",
                1000);

        assertThat(sanitized).doesNotContain("auth-secret", "billing-secret", "customer-secret")
                .contains("***");
    }
}
