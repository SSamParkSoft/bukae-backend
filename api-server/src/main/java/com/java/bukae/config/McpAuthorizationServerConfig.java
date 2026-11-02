package com.java.bukae.config;

import com.java.bukae.security.mcp.McpAuthorizationResponseHandler;
import com.java.bukae.security.mcp.McpAuthorizationService;
import com.java.bukae.security.mcp.McpBrowserAuthenticationFilter;
import com.java.bukae.security.mcp.McpBrowserFlowService;
import com.java.bukae.security.mcp.McpGrantAuthenticationProvider;
import com.java.bukae.security.mcp.McpOAuthRequestPolicy;
import com.java.bukae.security.mcp.McpPublicClientAuthentication;
import com.java.bukae.security.mcp.McpRefreshTokenGenerator;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadata;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.*;
import org.springframework.security.oauth2.server.authorization.web.authentication.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationConverter;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.util.Assert;

import java.net.URI;
import java.util.List;

/** AS 체인은 웹 JWT/MCP resource 체인 앞에서만 실행되며 필요한 설정이 없으면 기동을 거부한다. */
@Configuration(proxyBeanMethods = false)
public class McpAuthorizationServerConfig {
    @Bean
    @Order(-20)
    @ConditionalOnProperty(
            name = "app.mcp.auth.enabled",
            havingValue = "false",
            matchIfMissing = true)
    SecurityFilterChain disabledMcpAuthorizationServer(HttpSecurity http) throws Exception {
        return http.securityMatcher(
                        "/oauth2/authorize",
                        "/oauth2/token",
                        "/oauth2/revoke",
                        "/oauth2/jwks",
                        "/.well-known/oauth-authorization-server",
                        "/.well-known/oauth-protected-resource/**",
                        "/mcp-auth/**")
                .authorizeHttpRequests(a -> a.anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((q, s, x) -> s.setStatus(404)))
                .build();
    }

    @Bean
    @Order(-25)
    SecurityFilterChain unsupportedMcpOAuthEndpoints(HttpSecurity http) throws Exception {
        return http.securityMatcher(
                        "/oauth2/introspect",
                        "/oauth2/par",
                        "/oauth2/device_authorization",
                        "/oauth2/device_verification",
                        "/connect/register",
                        "/connect/logout",
                        "/userinfo",
                        "/.well-known/openid-configuration")
                .authorizeHttpRequests(auth -> auth.anyRequest().denyAll())
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(
                                        (request, response, error) -> response.setStatus(404)))
                .build();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
    public static class Enabled {
        @Value("${app.mcp.dcr.enabled:false}")
        private boolean dcrEnabled;
        @Value("${app.mcp.reference-create-enabled:false}")
        private boolean createEnabled;
        private final String issuer;
        private final String resource;
        private final RSAKey signingKey;
        private final JWKSet verificationKeys;

        public Enabled(
                @Value("${app.mcp.enabled:false}") boolean transport,
                @Value("${app.mcp.auth.issuer:}") String issuer,
                @Value("${app.mcp.auth.resource:}") String resource,
                @Value("${app.mcp.auth.signing-key-jwk:}") String signingKey,
                @Value("${app.mcp.auth.encryption-key:}") String encryptionKey,
                @Value("${app.mcp.auth.previous-public-jwks:}") String previousPublicKeys)
                throws java.text.ParseException {
            Assert.isTrue(transport, "MCP auth requires transport");
            Assert.isTrue(
                    validHttps(issuer)
                            && URI.create(issuer).getPath().isEmpty()
                            && validHttps(resource),
                    "MCP issuer/resource must be fixed HTTPS URLs");
            Assert.isTrue(resource.equals(issuer + "/mcp"), "MCP resource must belong to issuer");
            this.issuer = issuer;
            this.resource = resource;
            this.signingKey = RSAKey.parse(signingKey);
            Assert.isTrue(
                    this.signingKey.isPrivate()
                            && this.signingKey.getKeyID() != null
                            && this.signingKey.size() >= 2048,
                    "MCP requires a persisted private RSA key and kid");
            new com.java.bukae.security.mcp.McpCredentialCipher(encryptionKey);
            var keys = new java.util.ArrayList<com.nimbusds.jose.jwk.JWK>();
            keys.add(this.signingKey);
            if (!previousPublicKeys.isBlank()) {
                for (var key : JWKSet.parse(previousPublicKeys).getKeys()) {
                    Assert.isTrue(
                            key instanceof RSAKey rsa
                                    && !rsa.isPrivate()
                                    && rsa.size() >= 2048
                                    && key.getKeyID() != null
                                    && !key.getKeyID().equals(this.signingKey.getKeyID()),
                            "Previous MCP verification keys must be public RSA keys with distinct"
                                    + " kids");
                    Assert.isTrue(
                            keys.stream()
                                    .noneMatch(
                                            existing -> existing.getKeyID().equals(key.getKeyID())),
                            "MCP verification key ids must be unique");
                    keys.add(key);
                }
            }
            this.verificationKeys = new JWKSet(keys);
        }

        private static boolean validHttps(String value) {
            try {
                URI uri = URI.create(value);
                return "https".equals(uri.getScheme())
                        && uri.getHost() != null
                        && uri.getUserInfo() == null
                        && uri.getQuery() == null
                        && uri.getFragment() == null
                        && !value.endsWith("/");
            } catch (IllegalArgumentException error) {
                return false;
            }
        }

        @Bean
        AuthorizationServerSettings mcpAuthorizationServerSettings() {
            return AuthorizationServerSettings.builder().issuer(issuer).build();
        }

        @Bean
        com.nimbusds.jose.jwk.source.JWKSource<SecurityContext> mcpJwkSource() {
            return new ImmutableJWKSet<>(verificationKeys);
        }

        @Bean
        OAuth2TokenCustomizer<JwtEncodingContext> mcpJwtCustomizer() {
            return context -> {
                context.getJwsHeader().keyId(signingKey.getKeyID());
                context.getClaims()
                        .audience(new java.util.ArrayList<>(List.of(resource)))
                        .claim("client_id", context.getRegisteredClient().getClientId())
                        .claim("authorization_id", context.getAuthorization().getId());
                String connectionId =
                        context.getAuthorization()
                                .getAttribute(McpAuthorizationService.CONNECTION_ATTRIBUTE);
                if (connectionId != null) context.getClaims().claim("connection_id", connectionId);
            };
        }

        @Bean
        OAuth2TokenGenerator<?> mcpTokenGenerator(
                com.nimbusds.jose.jwk.source.JWKSource<SecurityContext> keys,
                OAuth2TokenCustomizer<JwtEncodingContext> customizer) {
            var jwt = new JwtGenerator(new NimbusJwtEncoder(keys));
            jwt.setJwtCustomizer(customizer);
            return new DelegatingOAuth2TokenGenerator(jwt, new OAuth2AccessTokenGenerator(),
                    new McpRefreshTokenGenerator());
        }

        @Bean
        @Order(-10)
        SecurityFilterChain mcpAuthorizationServerChain(
                HttpSecurity http,
                McpAuthorizationService authorizations,
                McpBrowserFlowService flows,
                HttpSessionCsrfTokenRepository csrf,
                RegisteredClientRepository clients)
                throws Exception {
            var configurer = OAuth2AuthorizationServerConfigurer.authorizationServer();
            var policy = new McpOAuthRequestPolicy(resource);
            var responses = new McpAuthorizationResponseHandler(issuer, clients);
            return http.securityMatcher(configurer.getEndpointsMatcher())
                    .with(
                            configurer,
                            as -> configureEndpoints(as, policy, responses, flows, authorizations, clients))
                    .requestCache(AbstractHttpConfigurer::disable)
                    .securityContext(
                            context ->
                                    context.securityContextRepository(
                                            new NullSecurityContextRepository()))
                    .addFilterAfter(
                            new McpBrowserAuthenticationFilter(flows, csrf), LogoutFilter.class)
                    .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .exceptionHandling(
                            errors ->
                                    errors.authenticationEntryPoint(
                                            (request, response, error) -> {
                                                if (request.getRequestURI()
                                                        .equals("/oauth2/authorize"))
                                                    flows.startLogin(request, response);
                                                else response.setStatus(401);
                                            }))
                    .build();
        }

        private void configureEndpoints(
                OAuth2AuthorizationServerConfigurer as,
                McpOAuthRequestPolicy policy,
                McpAuthorizationResponseHandler responses,
                McpBrowserFlowService flows,
                McpAuthorizationService authorizations, RegisteredClientRepository clients) {
            var publicClients = new McpPublicClientAuthentication(clients);
            as.clientAuthentication(
                    client -> client.authenticationConverters(converters -> {
                                clientConverters(converters);
                                converters.add(publicClients);
                            })
                            .authenticationProviders(providers -> {
                                providers.add(0, publicClients);
                                for (var provider : providers) {
                                    if (provider instanceof ClientSecretAuthenticationProvider secrets) {
                                        // SAS는 전역 web BCrypt bean을 자동 선택하지만 MCP secret은 {bcrypt} 접두사를 쓴다.
                                        // MCP provider만 분리해 기존 로그인 비밀번호 저장/검증 계약을 유지한다.
                                        secrets.setPasswordEncoder(
                                                PasswordEncoderFactories.createDelegatingPasswordEncoder());
                                    }
                                }
                            }));
            as.authorizationEndpoint(
                    endpoint -> {
                        endpoint.consentPage(issuer + "/mcp-auth/consent");
                        endpoint.authorizationResponseHandler(responses);
                        endpoint.errorResponseHandler(responses);
                        endpoint.authorizationRequestConverter(flows::convertAuthorization);
                        endpoint.authenticationProviders(
                                providers -> authorizeProviders(providers, policy));
                    });
            as.tokenEndpoint(
                    endpoint -> {
                        endpoint.accessTokenRequestConverters(this::grantConverters);
                        endpoint.authenticationProviders(
                                providers -> grantProviders(providers, policy, authorizations));
                    });
            as.tokenRevocationEndpoint(
                    endpoint ->
                            endpoint.authenticationProviders(
                                    providers ->
                                            providers.replaceAll(
                                                    provider ->
                                                            new McpGrantAuthenticationProvider(
                                                                    provider, authorizations))));
            as.authorizationServerMetadataEndpoint(
                    endpoint -> endpoint.authorizationServerMetadataCustomizer(this::metadata));
        }

        private void clientConverters(List<AuthenticationConverter> converters) {
            converters.removeIf(
                    converter ->
                            !(converter instanceof ClientSecretBasicAuthenticationConverter
                                    || converter
                                            instanceof ClientSecretPostAuthenticationConverter
                                    || converter instanceof PublicClientAuthenticationConverter));
        }

        private void grantConverters(List<AuthenticationConverter> converters) {
            converters.removeIf(
                    converter ->
                            !(converter instanceof OAuth2AuthorizationCodeAuthenticationConverter
                                    || converter
                                            instanceof OAuth2RefreshTokenAuthenticationConverter));
            converters.replaceAll(
                    converter ->
                            request -> {
                                // The resource server accepts Bearer only; never mint a bound token here.
                                if (request.getHeader("DPoP") != null)
                                    throw new org.springframework.security.oauth2.core
                                            .OAuth2AuthenticationException("invalid_request");
                                return converter.convert(request);
                            });
        }

        private void authorizeProviders(
                List<AuthenticationProvider> providers, McpOAuthRequestPolicy policy) {
            for (var provider : providers) {
                if (provider instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider code)
                    code.setAuthenticationValidator(policy);
            }
        }

        private void grantProviders(
                List<AuthenticationProvider> providers,
                McpOAuthRequestPolicy policy,
                McpAuthorizationService authorizations) {
            providers.removeIf(
                    provider ->
                            !(provider instanceof OAuth2AuthorizationCodeAuthenticationProvider
                                    || provider
                                            instanceof OAuth2RefreshTokenAuthenticationProvider));
            providers.replaceAll(
                    provider ->
                            new McpGrantAuthenticationProvider(
                                    policy.bindResource(provider, authorizations), authorizations));
        }

        private void metadata(OAuth2AuthorizationServerMetadata.Builder metadata) {
            metadata.scopes(scopes -> {
                scopes.clear();
                scopes.addAll(com.java.bukae.security.mcp.McpScopePolicy.defaults(createEnabled));
            });
            metadata.claim("authorization_response_iss_parameter_supported", true);
            if (dcrEnabled) metadata.claim("registration_endpoint", issuer + "/oauth2/register");
            metadata.tlsClientCertificateBoundAccessTokens(false);
            metadata.claims(
                    claims -> {
                        for (String unsupported :
                                List.of(
                                        "device_authorization_endpoint",
                                        "pushed_authorization_request_endpoint",
                                        "introspection_endpoint",
                                        "introspection_endpoint_auth_methods_supported",
                                        "introspection_endpoint_auth_signing_alg_values_supported",
                                        "token_endpoint_auth_signing_alg_values_supported",
                                        "revocation_endpoint_auth_signing_alg_values_supported",
                                        "dpop_signing_alg_values_supported"))
                            claims.remove(unsupported);
                    });
            metadata.grantTypes(
                            grants -> {
                                grants.clear();
                                grants.add("authorization_code");
                                grants.add("refresh_token");
                            })
                    .codeChallengeMethods(
                            methods -> {
                                methods.clear();
                                methods.add("S256");
                            })
                    .tokenRevocationEndpointAuthenticationMethods(
                            methods -> {
                                methods.clear();
                                methods.add("client_secret_basic");
                                methods.add("client_secret_post");
                                methods.add("none");
                            })
                    .tokenEndpointAuthenticationMethods(
                            methods -> {
                                methods.clear();
                                methods.add("client_secret_basic");
                                methods.add("client_secret_post");
                                methods.add("none");
                            });
        }
    }
}
