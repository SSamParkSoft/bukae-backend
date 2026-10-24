package com.java.bukae.user.dto.auth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 연결 관리 화면의 공개 계약. OAuth credential과 내부 authorization ID는 노출하지 않는다. */
public record McpConnectionsResponse(List<Connection> connections) {
    public record Connection(UUID id, String clientName, List<String> scopes, Instant connectedAt) {}
}
