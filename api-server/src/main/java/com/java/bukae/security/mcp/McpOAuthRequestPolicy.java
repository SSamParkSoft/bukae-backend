package com.java.bukae.security.mcp;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;

import java.util.function.Consumer;

/** 허용 resource 하나와 S256을 SAS 기본 검증에 추가한다. 기본 code/refresh provider는 보존한다. */
public final class McpOAuthRequestPolicy
        implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {
    private final String resource;

    public McpOAuthRequestPolicy(String resource) {
        this.resource = resource;
    }

    @Override
    public void accept(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        new OAuth2AuthorizationCodeRequestAuthenticationValidator().accept(context);
        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        var client = context.getRegisteredClient();
        if (client.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)) {
            try {
                McpClientPolicy.validate(client);
            } catch (IllegalArgumentException error) {
                throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                        new OAuth2Error(OAuth2ErrorCodes.INVALID_REQUEST), request);
            }
        }
        if (!client.getRedirectUris().contains(request.getRedirectUri())
                || !resource.equals(request.getAdditionalParameters().get("resource"))
                || !"S256".equals(request.getAdditionalParameters().get("code_challenge_method"))
                || !(request.getAdditionalParameters().get("code_challenge")
                        instanceof String challenge)
                || !challenge.matches("[A-Za-z0-9_-]{43}")
                || request.getScopes().isEmpty()
                || !McpScopePolicy.validGrant(request.getScopes())
) {
            throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                    new OAuth2Error(OAuth2ErrorCodes.INVALID_REQUEST), request);
        }
    }

    public AuthenticationProvider bindResource(
            AuthenticationProvider delegate, OAuth2AuthorizationService authorizations) {
        return new AuthenticationProvider() {
            @Override
            public Authentication authenticate(Authentication authentication) {
                String token;
                OAuth2TokenType type;
                java.util.Map<String, Object> parameters;
                if (authentication instanceof OAuth2AuthorizationCodeAuthenticationToken code) {
                    token = code.getCode();
                    type = new OAuth2TokenType("code");
                    parameters = code.getAdditionalParameters();
                } else if (authentication
                        instanceof OAuth2RefreshTokenAuthenticationToken refresh) {
                    token = refresh.getRefreshToken();
                    type = OAuth2TokenType.REFRESH_TOKEN;
                    parameters = refresh.getAdditionalParameters();
                } else return delegate.authenticate(authentication);
                var authorization = authorizations.findByToken(token, type);
                if (authorization != null) {
                    OAuth2AuthorizationRequest request =
                            authorization.getAttribute(OAuth2AuthorizationRequest.class.getName());
                    Object requested = parameters.get("resource");
                    if (request == null
                            || !resource.equals(request.getAdditionalParameters().get("resource"))
                            || !resource.equals(requested)) {
                        throw new OAuth2AuthenticationException(new OAuth2Error("invalid_target"));
                    }
                }
                if (authentication instanceof OAuth2RefreshTokenAuthenticationToken refresh
                        && !refresh.getScopes().isEmpty()
                        && !McpScopePolicy.validGrant(refresh.getScopes())) {
                    throw new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_SCOPE));
                }
                // SAS additionally checks the requested refresh scopes against the original grant.
                // Client capability upgrades must never become token grant upgrades.
                return delegate.authenticate(authentication);
            }

            @Override
            public boolean supports(Class<?> type) {
                return delegate.supports(type);
            }
        };
    }
}
