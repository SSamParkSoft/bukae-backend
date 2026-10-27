package com.java.bukae.security.mcp;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.authentication.AuthenticationConverter;

import java.util.Map;

/** SAS의 PKCE code 인증은 유지하고 public refresh/철회의 client 식별만 추가한다. */
public final class McpPublicClientAuthentication implements AuthenticationConverter, AuthenticationProvider {
    private final RegisteredClientRepository clients;

    public McpPublicClientAuthentication(RegisteredClientRepository clients) {
        this.clients = clients;
    }

    @Override
    public Authentication convert(HttpServletRequest request) {
        boolean refresh = "/oauth2/token".equals(request.getRequestURI())
                && "refresh_token".equals(request.getParameter("grant_type"));
        boolean revoke = "/oauth2/revoke".equals(request.getRequestURI());
        if (!"POST".equals(request.getMethod()) || (!refresh && !revoke)
                || request.getHeader("Authorization") != null || request.getParameter("client_secret") != null)
            return null;
        String[] ids = request.getParameterValues("client_id");
        if (ids == null || ids.length != 1 || ids[0].isBlank())
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_REQUEST);
        String[] tokens = request.getParameterValues(refresh ? "refresh_token" : "token");
        String[] grants = request.getParameterValues("grant_type");
        if (tokens == null || tokens.length != 1 || tokens[0].isBlank()
                || (refresh && (grants == null || grants.length != 1)))
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_REQUEST);
        return new OAuth2ClientAuthenticationToken(ids[0], ClientAuthenticationMethod.NONE,
                null, Map.of("bukae.mcp.public_bearer_request", true));
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        var candidate = (OAuth2ClientAuthenticationToken) authentication;
        if (!ClientAuthenticationMethod.NONE.equals(candidate.getClientAuthenticationMethod())
                || !Boolean.TRUE.equals(candidate.getAdditionalParameters().get("bukae.mcp.public_bearer_request")))
            return null;
        var client = clients.findByClientId(candidate.getPrincipal().toString());
        if (client == null || !client.getClientAuthenticationMethods().equals(java.util.Set.of(ClientAuthenticationMethod.NONE))
                || !Boolean.TRUE.equals(client.getClientSettings().getSetting(McpClientPolicy.DYNAMIC_SETTING)))
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
        McpClientPolicy.validate(client);
        // NONE proves no secret. The native grant provider and managed exchange/revoke must
        // still check the bearer token, exact client/family, resource, expiry and replay under lock.
        // Checking current refresh here would hide spent-token replay from the managed store.
        return new OAuth2ClientAuthenticationToken(client, ClientAuthenticationMethod.NONE, null);
    }

    @Override
    public boolean supports(Class<?> type) {
        return OAuth2ClientAuthenticationToken.class.isAssignableFrom(type);
    }
}
