package com.java.bukae.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class ProductionSecurityConfigValidator {

    private static final String DEV_JWT_SECRET = "dev-only-not-for-prod-32-byte-secret-key";
    private static final String DEV_ACCOUNT_IDENTITY_PEPPER = "dev-only-account-identity-32-byte-key";
    private static final Set<String> REQUIRED_SECRET_KEYS = Set.of(
            "app.jwt.secret",
            "app.security.refresh-token.pepper",
            "app.security.cookie-signing-secret",
            "app.security.account-identity-pepper");

    private final Environment environment;

    @PostConstruct
    void validate() {
        if (!isProductionProfile()) {
            return;
        }
        for (String key : REQUIRED_SECRET_KEYS) {
            String value = environment.getProperty(key);
            if (!StringUtils.hasText(value)) {
                throw new IllegalStateException(key + " must be configured in prod profile");
            }
            if (DEV_JWT_SECRET.equals(value)) {
                throw new IllegalStateException(key + " must not use the development fallback secret in prod profile");
            }
            if ("app.security.account-identity-pepper".equals(key)
                    && DEV_ACCOUNT_IDENTITY_PEPPER.equals(value)) {
                throw new IllegalStateException(key + " must not use the development fallback secret in prod profile");
            }
            if (value.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException(key + " must be at least 32 bytes in prod profile");
            }
        }

        String accountIdentityPepper = environment.getProperty("app.security.account-identity-pepper");
        for (String key : Set.of(
                "app.jwt.secret",
                "app.security.refresh-token.pepper",
                "app.security.cookie-signing-secret")) {
            if (accountIdentityPepper.equals(environment.getProperty(key))) {
                throw new IllegalStateException(
                        "app.security.account-identity-pepper must not equal " + key);
            }
        }
    }

    private boolean isProductionProfile() {
        return Arrays.asList(environment.getActiveProfiles()).contains("prod");
    }
}
