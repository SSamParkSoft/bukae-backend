package com.java.bukae.security.mcp;

import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;

import jakarta.servlet.http.*;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.web.authentication.OAuth2AuthorizationCodeRequestAuthenticationConverter;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/** 짧은 browser flow는 session에만 보관한다. MCP 전송과 웹 영구 로그인에는 session을 쓰지 않는다. */
public final class McpBrowserFlowService {
    public static final String FLOW_ATTRIBUTE = McpBrowserFlowService.class.getName();
    public static final String GOOGLE_CALLBACK_ATTRIBUTE = FLOW_ATTRIBUTE + ".google_callback";
    public static final String REQUEST_FLOW_ID = "bukae_flow_id";
    private final String resource;
    private final RegisteredClientRepository clients;
    private final OAuth2AuthorizationService authorizations;
    private final RefreshSessionService sessions;
    private final UserRepository users;
    private final OAuth2AuthorizationCodeRequestAuthenticationConverter converter =
            new OAuth2AuthorizationCodeRequestAuthenticationConverter();

    public McpBrowserFlowService(
            String resource,
            RegisteredClientRepository clients,
            OAuth2AuthorizationService authorizations,
            RefreshSessionService sessions,
            UserRepository users) {
        this.resource = resource;
        this.clients = clients;
        this.authorizations = authorizations;
        this.sessions = sessions;
        this.users = users;
    }

    public Optional<BrowserUser> browserUser(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return Optional.empty();
        return Arrays.stream(cookies)
                .filter(cookie -> cookie.getName().equals("refresh_token"))
                .findFirst()
                .flatMap(cookie -> sessions.findActiveUserId(cookie.getValue()))
                .flatMap(users::findById)
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .map(user -> new BrowserUser(user.getId(), user.getName(), user.getEmail(), user.getProfileImageUrl()));
    }

    // 같은 SAS validator를 통과한 요청만 session에 보관한다. 임의 return URL은 받지 않는다.
    public void capture(HttpServletRequest request, Optional<BrowserUser> user) {
        var token = (OAuth2AuthorizationCodeRequestAuthenticationToken) converter.convert(request);
        if (token == null) throw invalid();
        var client = clients.findByClientId(token.getClientId());
        if (client == null)
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
        new McpOAuthRequestPolicy(resource)
                .accept(
                        OAuth2AuthorizationCodeRequestAuthenticationContext.with(token)
                                .registeredClient(client)
                                .build());
        var original =
                OAuth2AuthorizationRequest.authorizationCode()
                        .authorizationUri(token.getAuthorizationUri())
                        .clientId(token.getClientId())
                        .redirectUri(token.getRedirectUri())
                        .state(token.getState())
                        .scopes(token.getScopes())
                        .additionalParameters(token.getAdditionalParameters())
                        .build();
        var flow =
                new Flow(
                        original, request.getQueryString(), user.map(BrowserUser::id).orElse(null));
        var session = request.getSession(true);
        session.setMaxInactiveInterval(600);
        session.setAttribute(FLOW_ATTRIBUTE, flow);
    }

    // 클라이언트가 보낸 flow ID를 덮어써 native SAS pending-consent 요청과 현재 browser session을 결합한다.
    public org.springframework.security.core.Authentication convertAuthorization(
            HttpServletRequest request) {
        var authentication = converter.convert(request);
        if (!(authentication instanceof OAuth2AuthorizationCodeRequestAuthenticationToken token))
            return authentication;
        Flow flow;
        try {
            flow = requireFlow(request);
        } catch (ResponseStatusException missing) {
            return authentication;
        }
        var parameters = new HashMap<>(token.getAdditionalParameters());
        parameters.put(REQUEST_FLOW_ID, flow.id.toString());
        return new OAuth2AuthorizationCodeRequestAuthenticationToken(
                token.getAuthorizationUri(),
                token.getClientId(),
                (org.springframework.security.core.Authentication) token.getPrincipal(),
                token.getRedirectUri(),
                token.getState(),
                token.getScopes(),
                parameters);
    }

    public void startLogin(HttpServletRequest request, HttpServletResponse response)
            throws java.io.IOException {
        var flow = requireFlow(request);
        response.sendRedirect("/oauth2/authorization/google?mcp_flow=" + flow.id);
    }

    // 기존 Google client가 생성한 state를 같은 session의 flow에 결합한다. 서명 cookie 복원만으로 로그인 성공을 주장하지 않는다.
    public void bindGoogleAuthorization(
            HttpServletRequest request, OAuth2AuthorizationRequest authorization) {
        String id = request.getParameter("mcp_flow");
        if (id == null) return;
        var flow = requireFlow(request);
        if (!flow.id.toString().equals(id)) throw invalid();
        flow.googleState = authorization.getState();
    }

    public void markGoogleCallback(
            HttpServletRequest request, OAuth2AuthorizationRequest authorization) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute(FLOW_ATTRIBUTE) instanceof Flow flow)) return;
        if (authorization != null
                && flow.googleState != null
                && flow.googleState.equals(authorization.getState())
                && flow.googleState.equals(request.getParameter("state")))
            request.setAttribute(GOOGLE_CALLBACK_ATTRIBUTE, flow.id);
    }

    public boolean isBoundGoogleCallback(HttpServletRequest request) {
        var session = request.getSession(false);
        return session != null
                && session.getAttribute(FLOW_ATTRIBUTE) instanceof Flow flow
                && flow.id.equals(request.getAttribute(GOOGLE_CALLBACK_ATTRIBUTE));
    }

    public String completeGoogleLogin(HttpServletRequest request, UUID userId) {
        if (!isBoundGoogleCallback(request)) throw invalid();
        requireFlow(request).userId = userId;
        return "/mcp-auth/resume";
    }

    public String failGoogleLogin(HttpServletRequest request) {
        finish(request);
        return "/mcp-auth/resume?error=login_failed";
    }

    public String resume(HttpServletRequest request) {
        var flow = requireFlow(request);
        var user = browserUser(request).orElseThrow(McpBrowserFlowService::invalid);
        if (flow.userId == null || !flow.userId.equals(user.id())) throw invalid();
        return "/oauth2/authorize?" + flow.query;
    }

    public Consent consent(HttpServletRequest request, String state) {
        var flow = requireFlow(request);
        var user = browserUser(request).orElseThrow(McpBrowserFlowService::invalid);
        if (flow.userId == null || !flow.userId.equals(user.id())) throw invalid();
        var authorization = authorizations.findByToken(state, new OAuth2TokenType("state"));
        if (authorization == null || !authorization.getPrincipalName().equals(user.id().toString()))
            throw invalid();
        OAuth2AuthorizationRequest original =
                authorization.getAttribute(OAuth2AuthorizationRequest.class.getName());
        var client = clients.findByClientId(flow.request.getClientId());
        if (original == null
                || client == null
                || !authorization.getRegisteredClientId().equals(client.getId())
                || !flow.id
                        .toString()
                        .equals(original.getAdditionalParameters().get(REQUEST_FLOW_ID))
                || !Objects.equals(original.getRedirectUri(), flow.request.getRedirectUri())
                || !Objects.equals(original.getState(), flow.request.getState())
                || !original.getScopes().equals(flow.request.getScopes())
                || !resource.equals(original.getAdditionalParameters().get("resource")))
            throw invalid();
        if (flow.consentState != null && !flow.consentState.equals(state)) throw invalid();
        flow.consentState = state;
        return new Consent(
                user,
                client.getClientId(),
                client.getClientName(),
                state,
                Set.copyOf(original.getScopes()));
    }

    // SAS authorize POST는 기본 CSRF 예외이므로 Spring의 XOR 해석/저장소를 재사용해 native provider 실행 전에 검증한다.
    public void guardConsent(
            HttpServletRequest request,
            org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository csrf) {
        var token = csrf.loadToken(request);
        String supplied =
                token == null
                        ? null
                        : new org.springframework.security.web.csrf
                                        .XorCsrfTokenRequestAttributeHandler()
                                .resolveCsrfTokenValue(request, token);
        if (token == null
                || supplied == null
                || !java.security.MessageDigest.isEqual(
                        token.getToken().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        supplied.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            throw invalid();
        for (String field : List.of("state", "client_id", "decision", token.getParameterName())) {
            String[] values = request.getParameterValues(field);
            if (values == null || values.length != 1) throw invalid();
        }
        var consent = consent(request, request.getParameter("state"));
        if (!consent.clientId().equals(request.getParameter("client_id"))) throw invalid();
        String decision = request.getParameter("decision");
        String[] submittedScopes = request.getParameterValues("scope");
        Set<String> scopes =
                submittedScopes == null ? Set.of() : new HashSet<>(Arrays.asList(submittedScopes));
        if (submittedScopes != null && scopes.size() != submittedScopes.length) throw invalid();
        if (!("approve".equals(decision) && scopes.equals(consent.scopes()))
                && !("cancel".equals(decision) && scopes.isEmpty())) throw invalid();
        var session = request.getSession(false);
        synchronized (session) {
            var flow = requireFlow(request);
            if (flow.consumed) throw invalid();
            flow.consumed = true;
            request.setAttribute(FLOW_ATTRIBUTE + ".accepted", flow.id);
        }
    }

    public Flow requireFlow(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null
                || !(session.getAttribute(FLOW_ATTRIBUTE) instanceof Flow flow)
                || !Instant.now().isBefore(flow.expiresAt)
                || flow.consumed)
            throw new ResponseStatusException(HttpStatus.GONE, "연결 요청이 만료됐습니다. 앱에서 다시 연결해 주세요.");
        return flow;
    }

    public void finish(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null) return;
        Object expected = request.getAttribute(FLOW_ATTRIBUTE + ".accepted");
        if (expected == null) expected = request.getAttribute(GOOGLE_CALLBACK_ATTRIBUTE);
        synchronized (session) {
            if (session.getAttribute(FLOW_ATTRIBUTE) instanceof Flow flow
                    && (expected == null || flow.id.equals(expected)))
                session.removeAttribute(FLOW_ATTRIBUTE);
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(
                HttpStatus.FORBIDDEN, "연결 요청을 확인할 수 없습니다. 앱에서 다시 연결해 주세요.");
    }

    /** 프로필은 표시용 HTTPS URL만 노출하며 서버에서는 외부 이미지를 가져오지 않는다. */
    public record BrowserUser(UUID id, String name, String email, String profileImageUrl) {
        public BrowserUser {
            try {
                var uri = profileImageUrl == null ? null : java.net.URI.create(profileImageUrl);
                if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())
                        || uri.getHost() == null || uri.getUserInfo() != null) profileImageUrl = null;
            } catch (IllegalArgumentException invalid) {
                profileImageUrl = null;
            }
        }
    }

    public record Consent(
            BrowserUser user,
            String clientId,
            String clientName,
            String state,
            Set<String> scopes) {}

    static final class Flow {
        final UUID id = UUID.randomUUID();
        final OAuth2AuthorizationRequest request;
        final String query;
        Instant expiresAt = Instant.now().plusSeconds(600);
        UUID userId;
        String googleState;
        String consentState;
        boolean consumed;

        Flow(OAuth2AuthorizationRequest request, String query, UUID userId) {
            this.request = request;
            this.query = query;
            this.userId = userId;
        }
    }
}
