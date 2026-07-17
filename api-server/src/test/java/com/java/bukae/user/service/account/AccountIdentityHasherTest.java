package com.java.bukae.user.service.account;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountIdentityHasherTest {

    @Test
    void hash_usesCanonicalProviderAndSubjectAndLowercaseHex() {
        AccountIdentityHasher hasher = new AccountIdentityHasher("pepper");

        String digest = hasher.hash("  GOOGLE ", "  subject-1  ");

        assertThat(digest)
                .isEqualTo("cb8e9edf2bcc3b654d68f98df6055ae4e52a7a9472b20b425862c160beb42249")
                .isLowerCase()
                .hasSize(64)
                .doesNotContain("subject-1");
    }

    @Test
    void hash_changesWhenPepperOrSubjectChanges() {
        String first = new AccountIdentityHasher("pepper-one").hash("google", "subject-1");

        assertThat(new AccountIdentityHasher("pepper-two").hash("google", "subject-1"))
                .isNotEqualTo(first);
        assertThat(new AccountIdentityHasher("pepper-one").hash("google", "subject-2"))
                .isNotEqualTo(first);
    }

    @Test
    void hash_rejectsBlankIdentityParts() {
        AccountIdentityHasher hasher = new AccountIdentityHasher("pepper");

        assertThatThrownBy(() -> hasher.hash(" ", "subject"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hasher.hash("google", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
