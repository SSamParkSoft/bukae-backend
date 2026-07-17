package com.java.bukae.user.service.account;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountWithdrawalFeatureGateTest {
    private static final UUID CANARY = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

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
    void invalidCanaryUuid_failsConfiguration() {
        assertThatThrownBy(() -> new AccountWithdrawalFeatureGate(true, "not-a-uuid"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
