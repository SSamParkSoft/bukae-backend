package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.Base64;

class McpCredentialCipherTest {
    @Test
    void randomizedCiphertextIsBoundToItsAuthorizationAndColumn() {
        var cipher = new McpCredentialCipher(Base64.getEncoder().encodeToString(new byte[32]));
        String encrypted = cipher.encrypt("credential", "family:refresh_token_value");
        assertThat(encrypted)
                .doesNotContain("credential")
                .isNotEqualTo(cipher.encrypt("credential", "family:refresh_token_value"));
        assertThat(cipher.decrypt(encrypted, "family:refresh_token_value")).isEqualTo("credential");
        assertThatThrownBy(() -> cipher.decrypt(encrypted, "other-family:refresh_token_value"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(encrypted, "family:authorization_code_value"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("credential", "family:refresh_token_value"))
                .isInstanceOf(IllegalStateException.class);
    }
}
