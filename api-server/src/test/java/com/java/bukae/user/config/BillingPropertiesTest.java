package com.java.bukae.user.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class BillingPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(BillingPropertiesConfiguration.class);

    @Test
    void defaults_shouldKeepPurchasesDisabledWithoutARealPaymentAdapter() {
        BillingProperties properties = new BillingProperties(false, null);

        assertThat(properties.purchaseEnabled()).isFalse();
        assertThat(properties.paymentAdapter()).isEqualTo("disabled");
    }

    @Test
    void springBinding_shouldReadTheBillingPurchaseGuard() {
        contextRunner
                .withPropertyValues(
                        "app.billing.purchase-enabled=false",
                        "app.billing.payment-adapter=disabled")
                .run(context -> {
                    BillingProperties properties = context.getBean(BillingProperties.class);
                    assertThat(properties.purchaseEnabled()).isFalse();
                    assertThat(properties.paymentAdapter()).isEqualTo("disabled");
                });
    }

    @Test
    void recoveryControls_shouldDefaultToOneDisabledTargetedAttempt() {
        contextRunner.run(context -> {
            BillingProperties properties = context.getBean(BillingProperties.class);

            assertThat(properties.renewalReconciliationEnabled()).isFalse();
            assertThat(properties.renewalReconciliationTargetOrderId()).isEmpty();
            assertThat(properties.renewalReconciliationMaxAttempts()).isEqualTo(1);
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(BillingProperties.class)
    static class BillingPropertiesConfiguration {
    }
}
