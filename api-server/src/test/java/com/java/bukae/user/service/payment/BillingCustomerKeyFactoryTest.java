package com.java.bukae.user.service.payment;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillingCustomerKeyFactoryTest {

    @Test
    void forUser_isStableOpaqueAndDifferentPerUser() {
        BillingCustomerKeyFactory factory = new BillingCustomerKeyFactory();
        UUID userId = UUID.fromString("3d80e8c9-6ad8-4e2a-a9bf-76fe46e110a8");

        String first = factory.forUser(userId);
        String second = factory.forUser(userId);

        assertThat(first).isEqualTo(second);
        assertThat(first).startsWith("bukae_c_");
        assertThat(first).doesNotContain(userId.toString());
        assertThat(first).hasSize(48);
        assertThat(first).matches("[A-Za-z0-9_-]{2,50}");
        assertThat(first).isNotEqualTo(factory.forUser(UUID.randomUUID()));
    }

    @Test
    void forUser_rejectsMissingUserId() {
        assertThatThrownBy(() -> new BillingCustomerKeyFactory().forUser(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
