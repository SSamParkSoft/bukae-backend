package com.java.bukae.user.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TossPaymentsPropertiesTest {

    private static final String VALID_KEY = Base64.getEncoder().encodeToString(new byte[32]);

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void canonicalAppBillingProperties_bindAndTossPropertiesValidateWhenEnabled() {
        contextRunner
                .withPropertyValues(
                        "app.billing.purchase-enabled=true",
                        "app.billing.payment-adapter=toss",
                        "app.toss.client-key=test-client-key",
                        "app.toss.secret-key=test-secret-key",
                        "app.toss.api-base-url=https://api.toss.test",
                        "app.toss.return-base-url=https://sandbox.bukae.test/billing/toss",
                        "app.toss.encryption-key=" + VALID_KEY,
                        "app.toss.encryption-key-version=1")
                .run(context -> {
                    BillingProperties billing = context.getBean(BillingProperties.class);
                    TossPaymentsProperties toss = context.getBean(TossPaymentsProperties.class);

                    assertThat(billing.purchaseEnabled()).isTrue();
                    assertThat(billing.paymentAdapter()).isEqualTo("toss");
                    assertThatCode(toss::validateWhenEnabled).doesNotThrowAnyException();
                });
    }

    @Test
    void disabledAdapter_allowsBlankProviderSecrets() {
        TossPaymentsProperties properties = new TossPaymentsProperties(
                "", "", URI.create("https://api.toss.test"), null, "", 1);

        assertThatCode(properties::validateWhenDisabled).doesNotThrowAnyException();
    }

    @Test
    void tossAdapter_requiresSecretAndHttpsReturnUrl() {
        TossPaymentsProperties properties = new TossPaymentsProperties(
                "client", "", URI.create("https://api.toss.test"),
                URI.create("http://sandbox.bukae.test/billing/toss"), VALID_KEY, 1);

        assertThatThrownBy(properties::validateWhenEnabled)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("secret");
    }

    @Test
    void tossAdapter_requiresExactly32DecodedEncryptionBytes() {
        TossPaymentsProperties properties = new TossPaymentsProperties(
                "client", "secret", URI.create("https://api.toss.test"),
                URI.create("https://sandbox.bukae.test/billing/toss"),
                Base64.getEncoder().encodeToString(new byte[31]), 1);

        assertThatThrownBy(properties::validateWhenEnabled)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32 bytes");
    }

    @Test
    void tossAdapter_rejectsNullOrBlankEncryptionKey() {
        TossPaymentsProperties nullKey = new TossPaymentsProperties(
                "client", "secret", URI.create("https://api.toss.test"),
                URI.create("https://sandbox.bukae.test/billing/toss"), null, 1);
        TossPaymentsProperties blankKey = new TossPaymentsProperties(
                "client", "secret", URI.create("https://api.toss.test"),
                URI.create("https://sandbox.bukae.test/billing/toss"), "   ", 1);

        assertThatThrownBy(nullKey::validateWhenEnabled)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("encryption key");
        assertThatThrownBy(blankKey::validateWhenEnabled)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("encryption key");
    }

    @Test
    void tossAdapterSelection_failsContextWhenSecretsAreMissing() {
        contextRunner
                .withUserConfiguration(ValidatorConfiguration.class)
                .withPropertyValues("app.billing.payment-adapter=toss")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(IllegalArgumentException.class));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({BillingProperties.class, TossPaymentsProperties.class})
    static class PropertiesConfiguration {
    }

    @Configuration(proxyBeanMethods = false)
    @Import(TossPaymentsConfigurationValidator.class)
    static class ValidatorConfiguration {
    }
}
