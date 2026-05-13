package com.java.bukae.user.service.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefreshTokenHasherTest {

    @Test
    void hash_shouldBeDeterministicAndNotExposeRawToken() {
        RefreshTokenHasher hasher = new RefreshTokenHasher("pepper-one");

        String first = hasher.hash("raw-refresh-token");
        String second = hasher.hash("raw-refresh-token");

        assertThat(first).isEqualTo(second);
        assertThat(first).hasSize(64);
        assertThat(first).doesNotContain("raw-refresh-token");
    }

    @Test
    void hash_shouldChangeWhenPepperChanges() {
        String first = new RefreshTokenHasher("pepper-one").hash("raw-refresh-token");
        String second = new RefreshTokenHasher("pepper-two").hash("raw-refresh-token");

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void hash_shouldRejectBlankTokens() {
        RefreshTokenHasher hasher = new RefreshTokenHasher("pepper");

        assertThatThrownBy(() -> hasher.hash(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");
    }
}
