package com.java.bukae.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityConfigValidatorTest {

    @Test
    void acceptsDistinctProductionSecretsIncludingAccountIdentityPepper() {
        assertThatCode(() -> validator(validEnvironment()).validate()).doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingAccountIdentityPepperInProduction() {
        MockEnvironment environment = validEnvironment();
        environment.setProperty("app.security.account-identity-pepper", "");

        assertThatThrownBy(() -> validator(environment).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.security.account-identity-pepper");
    }

    @Test
    void rejectsDevelopmentAccountIdentityPepperInProduction() {
        MockEnvironment environment = validEnvironment();
        environment.setProperty("app.security.account-identity-pepper", "dev-only-account-identity-32-byte-key");

        assertThatThrownBy(() -> validator(environment).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("development fallback");
    }

    @Test
    void rejectsShortAccountIdentityPepperInProduction() {
        MockEnvironment environment = validEnvironment();
        environment.setProperty("app.security.account-identity-pepper", "too-short");

        assertThatThrownBy(() -> validator(environment).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "app.jwt.secret",
            "app.security.refresh-token.pepper",
            "app.security.cookie-signing-secret"
    })
    void rejectsAccountIdentityPepperReuse(String reusedSecretKey) {
        MockEnvironment environment = validEnvironment();
        environment.setProperty(
                "app.security.account-identity-pepper",
                environment.getProperty(reusedSecretKey)
        );

        assertThatThrownBy(() -> validator(environment).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must not equal");
    }

    private ProductionSecurityConfigValidator validator(MockEnvironment environment) {
        return new ProductionSecurityConfigValidator(environment);
    }

    private MockEnvironment validEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        return environment
                .withProperty("app.jwt.secret", "jwt-production-secret-012345678901234567890")
                .withProperty("app.security.refresh-token.pepper", "refresh-production-secret-012345678901234567890")
                .withProperty("app.security.cookie-signing-secret", "cookie-production-secret-012345678901234567890")
                .withProperty("app.security.account-identity-pepper", "identity-production-secret-012345678901234567890");
    }
}
