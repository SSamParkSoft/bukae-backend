package com.java.bukae.security.mcp;

import org.springframework.security.oauth2.server.authorization.*;
import com.java.bukae.user.service.auth.McpConnectionService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;

/** 연결 요청마다 계정/권한을 다시 보여준다. 이전 승인 기록으로 재연결 동의를 건너뛰지 않는다. */
public final class McpExplicitConsentService implements OAuth2AuthorizationConsentService {
    private final OAuth2AuthorizationConsentService delegate;

    private final McpConnectionService connections;
    private final TransactionTemplate transaction;

    public McpExplicitConsentService(OAuth2AuthorizationConsentService delegate,
            McpConnectionService connections, PlatformTransactionManager manager) {
        this.delegate = delegate;
        this.connections = connections;
        this.transaction = new TransactionTemplate(manager);
    }

    @Override
    public void save(OAuth2AuthorizationConsent consent) {
        transaction.executeWithoutResult(status -> {
            connections.lockPair(UUID.fromString(consent.getPrincipalName()), consent.getRegisteredClientId());
            delegate.save(consent);
        });
    }

    @Override
    public void remove(OAuth2AuthorizationConsent consent) {
        transaction.executeWithoutResult(status -> {
            connections.lockPair(UUID.fromString(consent.getPrincipalName()), consent.getRegisteredClientId());
            delegate.remove(consent);
        });
    }

    @Override
    public OAuth2AuthorizationConsent findById(String clientId, String principalName) {
        return null;
    }
}
