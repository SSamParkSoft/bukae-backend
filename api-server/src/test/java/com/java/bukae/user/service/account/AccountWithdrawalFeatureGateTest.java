package com.java.bukae.user.service.account;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountWithdrawalFeatureGateTest {
    private static final UUID CANARY = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AccountWithdrawalFeatureGateConfiguration.class);

    @Test
    void disabled_deniesEveryUser() {
        assertThat(new AccountWithdrawalFeatureGate(false, "").allows(CANARY)).isFalse();
    }

    @Test
    void enabledWithCanary_allowsOnlyExactIds() {
        AccountWithdrawalFeatureGate gate = new AccountWithdrawalFeatureGate(true, " " + CANARY + " ");

        assertThat(gate.allows(CANARY)).isTrue();
        assertThat(gate.allows(OTHER)).isFalse();
    }

    @Test
    void enabledWithoutCanary_allowsEveryUser() {
        assertThat(new AccountWithdrawalFeatureGate(true, "").allows(OTHER)).isTrue();
    }

    @Test
    void enabledWithoutCanary_deniesNullUser() {
        assertThat(new AccountWithdrawalFeatureGate(true, "").allows(null)).isFalse();
    }

    @Test
    void invalidCanaryUuid_failsConfiguration() {
        assertThatThrownBy(() -> new AccountWithdrawalFeatureGate(true, "not-a-uuid"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidCanaryUuid_failsSpringConfigurationStartup() {
        contextRunner
                .withPropertyValues(
                        "app.account-withdrawal.enabled=true",
                        "app.account-withdrawal.canary-user-ids=not-a-uuid")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AccountWithdrawalFeatureGate.class)
    static class AccountWithdrawalFeatureGateConfiguration {
    }
}
