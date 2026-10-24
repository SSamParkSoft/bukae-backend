package com.java.bukae.security.mcp;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 매 HTTP 요청에서 검증한 권한. SDK의 비동기 경계에는 thread-local 대신 이 값을 전달한다. */
public record McpRequestPrincipal(
        UUID userId,
        String clientId,
        UUID connectionId,
        String authorizationId,
        Set<String> scopes) {
    public static final String ATTRIBUTE = McpRequestPrincipal.class.getName();

    public McpRequestPrincipal {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(clientId);
        Objects.requireNonNull(connectionId);
        Objects.requireNonNull(authorizationId);
        scopes = Set.copyOf(scopes);
    }
}
