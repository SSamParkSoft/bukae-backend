package com.java.bukae.user.service.payment;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillingKeyCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(
            "01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));

    @Test
    void encryptDecrypt_roundTripsWithVersionPrefixAndRandomIv() {
        BillingKeyCipher cipher = new BillingKeyCipher(KEY, 1);

        String first = cipher.encrypt("billing-key");
        String second = cipher.encrypt("billing-key");

        assertThat(first).startsWith("v1:");
        assertThat(second).startsWith("v1:");
        assertThat(first).isNotEqualTo(second);
        assertThat(cipher.decrypt(first)).isEqualTo("billing-key");
        assertThat(cipher.decrypt(second)).isEqualTo("billing-key");
    }

    @Test
    void decrypt_rejectsTamperingAndWrongVersionWithoutReturningPlaintext() {
        BillingKeyCipher cipher = new BillingKeyCipher(KEY, 1);
        String encrypted = cipher.encrypt("billing-key");
        BillingKeyCipher wrongKey = new BillingKeyCipher(
                Base64.getEncoder().encodeToString(
                        "abcdefabcdefabcdefabcdefabcdefab".getBytes(StandardCharsets.UTF_8)), 1);
        char replacement = encrypted.endsWith("A") ? 'B' : 'A';
        String tampered = encrypted.substring(0, encrypted.length() - 1) + replacement;

        assertThat(encrypted).doesNotContain("billing-key");
        assertThat(tampered).isNotEqualTo(encrypted);
        assertThatThrownBy(() -> cipher.decrypt(tampered))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> wrongKey.decrypt(encrypted))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cipher.decrypt(encrypted.replaceFirst("^v1:", "v2:")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void encrypt_rejectsBlankPlaintextAndInvalidKeyConfiguration() {
        assertThatThrownBy(() -> new BillingKeyCipher(KEY, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BillingKeyCipher("not-base64", 1))
                .isInstanceOf(IllegalArgumentException.class);
        BillingKeyCipher cipher = new BillingKeyCipher(KEY, 1);

        assertThatThrownBy(() -> cipher.encrypt(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
