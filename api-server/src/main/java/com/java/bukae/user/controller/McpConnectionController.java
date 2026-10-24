package com.java.bukae.user.controller;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.auth.McpConnectionsResponse;
import com.java.bukae.user.service.auth.McpConnectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** 기존 웹 인증으로만 연결을 관리한다. MCP resource의 Bearer 인증과 별도 HTTP 경계다. */
@RestController
@RequestMapping("/api/v1/me/mcp-connections")
@ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
@RequiredArgsConstructor
public class McpConnectionController {
    private final McpConnectionService connections;

    @GetMapping
    public ResponseEntity<McpConnectionsResponse> list(@AuthenticationPrincipal UserPrincipal principal) {
        var items = connections.listActive(principal.getId()).stream()
                .map(item -> new McpConnectionsResponse.Connection(
                        item.id(), item.clientName(), item.scopes(), item.connectedAt()))
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new McpConnectionsResponse(items));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        // 소유권 검사와 철회는 service의 동일 transaction/lock 안에서 처리한다.
        if (!connections.revokeOwned(principal.getId(), id)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
