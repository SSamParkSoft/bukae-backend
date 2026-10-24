package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.UUID;

class McpRequestPrincipalTest {
    @Test
    void scopesAreSnapshotRatherThanSharedMutableAuthenticationState() {
        var scopes = new HashSet<String>();
        scopes.add("reference:read");
        var principal =
                new McpRequestPrincipal(
                        UUID.randomUUID(), "client", UUID.randomUUID(), "family", scopes);
        scopes.clear();
        assertThat(principal.scopes()).containsExactly("reference:read");
        assertThatThrownBy(() -> principal.scopes().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
