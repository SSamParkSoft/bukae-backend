package com.java.bukae.security.mcp;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;

/** SAS 기본 provider 실행 전체를 연결 lock/transaction 안으로 옮기는 좁은 decorator. */
public final class McpGrantAuthenticationProvider implements AuthenticationProvider {
    private final AuthenticationProvider delegate;
    private final McpAuthorizationService connections;

    public McpGrantAuthenticationProvider(
            AuthenticationProvider delegate, McpAuthorizationService connections) {
        this.delegate = delegate;
        this.connections = connections;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        if (authentication
                instanceof
                org.springframework.security.oauth2.server.authorization.authentication
                                        .OAuth2TokenRevocationAuthenticationToken
                                revoke) {
            return connections.revoke(revoke, () -> delegate.authenticate(authentication));
        }
        return connections.exchange(authentication, () -> delegate.authenticate(authentication));
    }

    @Override
    public boolean supports(Class<?> type) {
        return delegate.supports(type);
    }
}
