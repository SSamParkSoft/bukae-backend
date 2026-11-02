package com.java.bukae.config;

import com.java.bukae.security.mcp.McpRequestPrincipal;
import com.java.bukae.security.mcp.McpRequestLimitFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import com.java.bukae.security.mcp.McpResourceAuthenticationConverter;
import com.java.bukae.user.service.auth.McpConnectionService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** 로컬에 보존된 AS 키를 공유하되 웹 HMAC decoder/cookie와 MCP resource 인증을 분리한다. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
@org.springframework.context.annotation.Import(McpResourceSecurityConfig.ProtectedResourceMetadata.class)
public class McpResourceSecurityConfig {
    public static final String METADATA_PATH = "/.well-known/oauth-protected-resource/mcp";

    @Bean
    FilterRegistrationBean<McpRequestLimitFilter> mcpRequestLimitFilter(RateLimitConfig policy) {
        // Filter 자체는 bean/component로 등록하지 않아 servlet 자동 등록과 중복 실행되지 않는다.
        var registration = new FilterRegistrationBean<>(new McpRequestLimitFilter(policy));
        registration.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER - 1);
        return registration;
    }

    @Bean
    @Order(0)
    SecurityFilterChain enabledMcpSecurityFilterChain(HttpSecurity http,
            JWKSource<SecurityContext> keys, McpConnectionService connections,
            RegisteredClientRepository clients,
            @Value("${app.mcp.auth.issuer}") String issuer,
            @Value("${app.mcp.auth.resource}") String resource) throws Exception {
        // 자체 JWKS HTTP 요청 없이 active/previous RSA public keys로 검증한다.
        var processor = new DefaultJWTProcessor<SecurityContext>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
        var decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtTimestampValidator(Duration.ZERO),
                jwt -> jwt.getExpiresAt() != null && List.of(resource).equals(jwt.getAudience())
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        AuthenticationEntryPoint challenge = (request, response, error) -> {
            response.setStatus(401);
            response.setHeader("WWW-Authenticate", "Bearer resource_metadata=\"" + issuer + METADATA_PATH + "\"");
        };
        return http.securityMatcher("/mcp", "/mcp/**", METADATA_PATH)
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .authorizeHttpRequests(auth -> auth.requestMatchers(METADATA_PATH).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(challenge))
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(challenge)
                        .jwt(jwt -> jwt.decoder(decoder)
                                .jwtAuthenticationConverter(new McpResourceAuthenticationConverter(connections, clients))))
                .addFilterAfter((request, response, chain) -> {
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    if (authentication != null && authentication.getDetails() instanceof McpRequestPrincipal verified) {
                        // 이 thread에서 검증된 값을 request에 복사한다. SDK의 비동기 실행은
                        // McpConfig.contextExtractor가 만든 불변 context만 소비해야 한다.
                        request.setAttribute(McpRequestPrincipal.ATTRIBUTE, verified);
                    }
                    chain.doFilter(request, response);
                }, BearerTokenAuthenticationFilter.class)
                .build();
    }

    @RestController
    @ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
    static class ProtectedResourceMetadata {
        private final String issuer;
        private final String resource;
        @Value("${app.mcp.reference-create-enabled:false}")
        private boolean createEnabled;

        ProtectedResourceMetadata(@Value("${app.mcp.auth.issuer}") String issuer,
                @Value("${app.mcp.auth.resource}") String resource) {
            this.issuer = issuer;
            this.resource = resource;
        }

        @GetMapping(METADATA_PATH)
        Map<String, Object> metadata() {
            return Map.of("resource", resource, "authorization_servers", List.of(issuer),
                    "scopes_supported", com.java.bukae.security.mcp.McpScopePolicy.defaults(createEnabled), "bearer_methods_supported", List.of("header"));
        }
    }
}
