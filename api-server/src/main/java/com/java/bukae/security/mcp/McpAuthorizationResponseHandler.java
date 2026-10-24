package com.java.bukae.security.mcp;

import jakarta.servlet.http.*;

import org.springframework.security.core.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.authentication.*;
import org.springframework.web.util.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** SAS가 검증한 redirect/code/state를 유지하고 RFC9207 issuer만 응답에 추가한다. */
public final class McpAuthorizationResponseHandler
        implements AuthenticationSuccessHandler, AuthenticationFailureHandler {
    private final String issuer;
    private final RegisteredClientRepository clients;

    public McpAuthorizationResponseHandler(String issuer, RegisteredClientRepository clients) {
        this.issuer = issuer;
        this.clients = clients;
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        var code = (OAuth2AuthorizationCodeRequestAuthenticationToken) authentication;
        var uri =
                UriComponentsBuilder.fromUriString(code.getRedirectUri())
                        .queryParam("code", code.getAuthorizationCode().getTokenValue());
        redirect(request, response, uri, code.getState());
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception)
            throws IOException {
        var error = (OAuth2AuthorizationCodeRequestAuthenticationException) exception;
        var token = error.getAuthorizationCodeRequestAuthentication();
        var client = token == null ? null : clients.findByClientId(token.getClientId());
        if (client == null || !client.getRedirectUris().contains(token.getRedirectUri())) {
            response.sendError(400, "Invalid authorization request");
            return;
        }
        var uri =
                UriComponentsBuilder.fromUriString(token.getRedirectUri())
                        .queryParam("error", error.getError().getErrorCode());
        redirect(request, response, uri, token.getState());
    }

    private void redirect(
            HttpServletRequest request,
            HttpServletResponse response,
            UriComponentsBuilder uri,
            String state)
            throws IOException {
        if (state != null) uri.queryParam("state", UriUtils.encode(state, StandardCharsets.UTF_8));
        uri.queryParam("iss", UriUtils.encode(issuer, StandardCharsets.UTF_8));
        new DefaultRedirectStrategy()
                .sendRedirect(request, response, uri.build(true).toUriString());
    }
}
