package com.java.bukae.user.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Base64;

@ConfigurationProperties(prefix = "app.toss")
public record TossPaymentsProperties(
        String clientKey,
        String secretKey,
        URI apiBaseUrl,
        URI returnBaseUrl,
        String encryptionKey,
        int encryptionKeyVersion
) {

    public void validateWhenEnabled() {
        requireText(clientKey, "client key");
        requireText(secretKey, "secret key");
        if (returnBaseUrl == null || !"https".equalsIgnoreCase(returnBaseUrl.getScheme())
                || returnBaseUrl.getHost() == null) {
            throw new IllegalArgumentException("return base URL must use HTTPS");
        }
        if (apiBaseUrl == null || !"https".equalsIgnoreCase(apiBaseUrl.getScheme())
                || apiBaseUrl.getHost() == null) {
            throw new IllegalArgumentException("Toss API base URL must use HTTPS");
        }
        if (encryptionKeyVersion <= 0) {
            throw new IllegalArgumentException("encryption key version must be positive");
        }
        requireText(encryptionKey, "encryption key");
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encryptionKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("encryption key must be valid Base64", exception);
        }
        if (decoded.length != 32) {
            throw new IllegalArgumentException("encryption key must decode to exactly 32 bytes");
        }
    }

    public void validateWhenDisabled() {
        // Provider secrets remain optional while the adapter is disabled.
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}

@Component
final class TossPaymentsConfigurationValidator {
    private final BillingProperties billingProperties;
    private final TossPaymentsProperties tossPaymentsProperties;

    TossPaymentsConfigurationValidator(
            BillingProperties billingProperties,
            TossPaymentsProperties tossPaymentsProperties
    ) {
        this.billingProperties = billingProperties;
        this.tossPaymentsProperties = tossPaymentsProperties;
    }

    @PostConstruct
    void validate() {
        if (billingProperties.tossAdapterSelected()) {
            tossPaymentsProperties.validateWhenEnabled();
        } else {
            tossPaymentsProperties.validateWhenDisabled();
        }
    }
}
