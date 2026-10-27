package com.java.bukae.security.mcp;

import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.*;

import java.time.Instant;
import java.util.Base64;

/** SAS는 public code grant의 refresh 발급을 생략한다. MCP는 기존 회전/재사용 탐지로 보호한다. */
public final class McpRefreshTokenGenerator implements OAuth2TokenGenerator<OAuth2RefreshToken> {
    private final OAuth2RefreshTokenGenerator standard = new OAuth2RefreshTokenGenerator();
    private final Base64StringKeyGenerator entropy = new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), 96);

    @Override
    public OAuth2RefreshToken generate(OAuth2TokenContext context) {
        if (!OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())) return null;
        var client = context.getRegisteredClient();
        if (!client.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE))
            return standard.generate(context);
        McpClientPolicy.validate(client);
        if (!client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)) return null;
        var now = Instant.now();
        return new OAuth2RefreshToken(entropy.generateKey(), now,
                now.plus(client.getTokenSettings().getRefreshTokenTimeToLive()));
    }
}
