package com.java.bukae.user.entity.account;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserWithdrawalTest {

    @Test
    void withdraw_persistsBetaIneligibleStateForReRegistration() {
        User user = User.builder()
                .id(UUID.randomUUID())
                .email("user@example.com")
                .name("User")
                .provider("google")
                .providerId("subject-1")
                .status(UserStatus.ACTIVE)
                .build();

        user.withdraw(Instant.parse("2026-07-17T00:00:00Z"));

        assertThat(user.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        assertThat(user.isBetaInitialGrantEligible()).isFalse();
    }
}
