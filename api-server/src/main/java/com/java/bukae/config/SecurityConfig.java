package com.java.bukae.config;

import com.java.bukae.security.admin.AdminCookieAccessService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.filter.AuthenticatedUserMdcFilter;
import com.java.bukae.security.filter.AdminSwaggerAccessFilter;
import com.java.bukae.security.filter.RequestBodyCachingFilter;
import com.java.bukae.security.filter.RequestMdcFilter;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtPrincipalAuthenticationConverter;
import com.java.bukae.security.jwt.RefreshAwareBearerTokenResolver;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.security.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.access.expression.WebExpressionAuthorizationManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * [Spring Security 통합 보안 설정]
 * <p>
 * JWT 기반 Stateless REST API 보안 모델을 정의합니다.
 * 세션을 사용하지 않으며, CSRF/FormLogin 등을 비활성화하고 JWT 필터를 통해 인증을 처리합니다.
 * </p>
 * <p>
 * <b>보안 강화 조치:</b>
 * <ul>
 * <li><b>Secure Headers:</b> X-Frame-Options, XSS-Protection, HSTS 등 표준 보안 헤더
 * 적용</li>
 * <li><b>Stateless:</b> 세션 생성 정책을 STATELESS로 설정하여 서버 자원 절약</li>
 * <li><b>CORS:</b> 화이트리스트 기반의 엄격한 출처 허용</li>
 * </ul>
 * </p>
 */
@Slf4j
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

        private final JwtAuthenticationEntryPoint authenticationEntryPoint;
        private final JwtAccessDeniedHandler accessDeniedHandler;

        private final CustomOAuth2UserService customOAuth2UserService;
        private final OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
        private final OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
        private final HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
        private final ObjectProvider<AdminCookieAccessService> adminCookieAccessServiceProvider;
        private final UserAccessTokenValidator userAccessTokenValidator;

        @Value("${app.cors.allowed-origins}")
        private List<String> allowedOrigins;

        @Value("${app.jwt.secret}")
        private String jwtSecret;

        @Value("${app.jwt.issuer}")
        private String jwtIssuer;

        @Value("${app.jwt.audience}")
        private String jwtAudience;

        @Value("${app.jwt.clock-skew-seconds:60}")
        private long jwtClockSkewSeconds;

        /**
         * 악성 봇 스캔 차단 패턴 목록
         * <p>
         * PHP 취약점 공격, 관리자 페이지 스캔 등 불필요한 로그를 유발하는 자동화 공격 패턴
         * </p>
         */
        private static final List<String> MALICIOUS_PATTERNS = Arrays.asList(
                        "/phpunit", "/php", "/eval-stdin",
                        "/wp-admin", "/cgi-bin", "/.env",
                        "/access_log", "/web-inf", "/actuator/gateway");

        private static final WebExpressionAuthorizationManager INTERNAL_NETWORK_ONLY =
                        new WebExpressionAuthorizationManager(
                                        "hasIpAddress('127.0.0.1')"
                                                        + " or hasIpAddress('10.0.0.0/8')"
                                                        + " or hasIpAddress('172.16.0.0/12')"
                                                        + " or hasIpAddress('192.168.0.0/16')");

        private static final String[] ADMIN_SWAGGER_PATHS = {
                        "/admin/swagger",
                        "/admin/swagger/**",
                        "/swagger-ui.html",
                        "/swagger-ui/**",
                        "/v3/api-docs",
                        "/v3/api-docs/**",
                        "/webjars/swagger-ui/**"
        };

        /**
         * 비밀번호 해싱을 위한 표준 인코더
         * <p>
         * BCrypt는 단방향 해시 + Salt를 제공하여 실무에서 안전성이 검증된 방식
         * </p>
         */
        @Bean
        public PasswordEncoder passwordEncoder() {
                return new BCryptPasswordEncoder();
        }

        /**
         * Spring Security 메인 필터 체인 구성
         */
        @Bean
        public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
                log.info("[SECURITY] Security Filter Chain 초기화");

                http
                                // ------------------------------------------------------------------
                                // 1️⃣ 기본 보안 메커니즘 비활성화 (REST API 최적화)
                                // ------------------------------------------------------------------
                                .httpBasic(AbstractHttpConfigurer::disable)
                                .formLogin(AbstractHttpConfigurer::disable)
                                .csrf(AbstractHttpConfigurer::disable)
                                .cors(cors -> cors.configurationSource(corsConfigurationSource()))

                                // ------------------------------------------------------------------
                                // [NEW] 1.5️⃣ 보안 헤더 설정 (XSS, Clickjacking 방지)
                                // ------------------------------------------------------------------
                                .headers(headers -> headers
                                                .frameOptions(frameOptions -> frameOptions.sameOrigin()) // iFrame 허용 범위
                                                                                                         // (SameOrigin)
                                                .httpStrictTransportSecurity(hsts -> hsts
                                                                .includeSubDomains(true)
                                                                .preload(true)
                                                                .maxAgeInSeconds(31536000) // 1년
                                                ))

                                // ------------------------------------------------------------------
                                // 2️⃣ 세션 정책: 완전 Stateless
                                // ------------------------------------------------------------------
                                .sessionManagement(session -> session
                                                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                                // ------------------------------------------------------------------
                                // 3️⃣ 인증 / 인가 실패 처리
                                // ------------------------------------------------------------------
                                .exceptionHandling(exception -> exception
                                                .authenticationEntryPoint(authenticationEntryPoint) // 401
                                                .accessDeniedHandler(accessDeniedHandler) // 403
                                )

                                // ------------------------------------------------------------------
                                // 4️⃣ 요청별 접근 제어 정책
                                // ------------------------------------------------------------------
                                .authorizeHttpRequests(auth -> auth
                                                // 관리자 Swagger 문서. AdminSwaggerAccessFilter가 refresh cookie 기반
                                                // 관리자 인증을 SecurityContext로 승격하고, Bearer ADMIN 토큰도 허용한다.
                                                .requestMatchers(ADMIN_SWAGGER_PATHS).hasRole("ADMIN")

                                                // 정적 리소스
                                                .requestMatchers(PathRequest.toStaticResources().atCommonLocations())
                                                .permitAll()
                                                .requestMatchers(
                                                                "/favicon.ico",
                                                                "/error")
                                                .permitAll()

                                                // 인증 관련 엔드포인트
                                                .requestMatchers("/api/v1/auth/login", "/api/v1/auth/refresh")
                                                .permitAll()
                                                .requestMatchers("/oauth2/**", "/").permitAll()

                                                // 헬스체크
                                                .requestMatchers("/actuator/health/**").permitAll()
                                                .requestMatchers("/actuator/prometheus").access(INTERNAL_NETWORK_ONLY)

                                                // 관리자 모니터링 HTML/JSON은 컨트롤러가 refresh cookie 기반으로 별도 접근 검사를 수행한다.
                                                .requestMatchers(
                                                                "/admin/monitoring",
                                                                "/admin/monitoring/summary",
                                                                "/admin/monitoring/grafana/**")
                                                .permitAll()

                                                // AI worker 내부 progress ingest API. 실제 접근 제어는 전용 토큰 헤더로 한 번 더 수행한다.
                                                .requestMatchers(
                                                                "/api/internal/project-runtime/**",
                                                                "/api/internal/observability/**")
                                                .permitAll()

                                                // Toss webhook은 provider callback이므로 인증 없이 durable ingest만 허용한다.
                                                .requestMatchers("/api/v1/billing/webhooks/toss")
                                                .permitAll()

                                                // 관리자 API
                                                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")

                                                // 그 외 모든 API는 인증 필수
                                                .anyRequest().authenticated())

                                // ------------------------------------------------------------------
                                // 5️⃣ OAuth2 로그인 설정 (JWT 발급을 위한 진입점)
                                // ------------------------------------------------------------------
                                .oauth2Login(oauth2 -> oauth2
                                                .authorizationEndpoint(endpoint -> endpoint
                                                                .baseUri("/oauth2/authorization")
                                                                .authorizationRequestRepository(
                                                                                authorizationRequestRepository))
                                                .userInfoEndpoint(userInfo -> userInfo
                                                                .userService(customOAuth2UserService))
                                                .successHandler(oAuth2SuccessHandler)
                                                .failureHandler(oAuth2FailureHandler))

                                // ------------------------------------------------------------------
                                // 6️⃣ Spring 표준 Resource Server JWT 검증
                                // ------------------------------------------------------------------
                                .oauth2ResourceServer(oauth2 -> oauth2
                                                .bearerTokenResolver(refreshAwareBearerTokenResolver())
                                                .authenticationEntryPoint(authenticationEntryPoint)
                                                .accessDeniedHandler(accessDeniedHandler)
                                                .jwt(jwt -> jwt
                                                                .decoder(jwtDecoder())
                                                                .jwtAuthenticationConverter(
                                                                                jwtPrincipalAuthenticationConverter())))

                                // ------------------------------------------------------------------
                                // 7️⃣ 요청 추적 및 악성 패턴 차단 필터 등록
                                // ------------------------------------------------------------------
                                .addFilterBefore((request, response, chain) -> {
                                        HttpServletRequest req = (HttpServletRequest) request;
                                        HttpServletResponse res = (HttpServletResponse) response;
                                        String uri = req.getRequestURI();

                                        // 악성 패턴 포함 여부 검사 (대소문자 무시)
                                        boolean isMalicious = MALICIOUS_PATTERNS.stream()
                                                        .anyMatch(pattern -> uri.toLowerCase()
                                                                        .contains(pattern.toLowerCase()));

                                        if (isMalicious) {
                                                String remoteAddr = req.getRemoteAddr();
                                                // 로그 다이어트: 경고 로그는 남기되, 스택 트레이스는 없음
                                                log.warn("[블랙리스트 차단] 악성 봇 스캔 차단 - IP: {}, URI: {}", remoteAddr, uri);

                                                res.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                                                res.setContentType("application/json");
                                                res.setCharacterEncoding("UTF-8");
                                                res.getWriter().write(
                                                                "{\"error\": \"Bad Request\", \"message\": \"Invalid request.\"}");
                                                return; // 필터 체인 중단
                                        }
                                        chain.doFilter(request, response);
                                }, UsernamePasswordAuthenticationFilter.class)
                                .addFilterBefore(requestBodyCachingFilter(), UsernamePasswordAuthenticationFilter.class)
                                .addFilterBefore(requestMdcFilter(), UsernamePasswordAuthenticationFilter.class)
                                .addFilterAfter(authenticatedUserMdcFilter(), BearerTokenAuthenticationFilter.class);

                AdminCookieAccessService adminCookieAccessService = adminCookieAccessServiceProvider.getIfAvailable();
                if (adminCookieAccessService != null) {
                        http.addFilterBefore(
                                        new AdminSwaggerAccessFilter(adminCookieAccessService),
                                        BearerTokenAuthenticationFilter.class);
                }

                return http.build();
        }

        /**
         * CORS 중앙 설정
         * <p>
         * 프론트엔드에서 Authorization / Set-Cookie 헤더 접근이 가능하도록 노출 설정
         * </p>
         */
        @Bean
        public CorsConfigurationSource corsConfigurationSource() {
                CorsConfiguration configuration = new CorsConfiguration();
                configuration.setAllowedOrigins(allowedOrigins);
                configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                configuration.setAllowedHeaders(List.of("*"));
                configuration.setAllowCredentials(true);
                configuration.setExposedHeaders(List.of("Authorization", "Set-Cookie"));

                UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", configuration);
                return source;
        }

        /**
         * Resource Server 표준 JWT 검증기.
         * <p>
         * 서명, exp/nbf, issuer, audience를 Spring Security 검증 체인에서 처리한다.
         * </p>
         */
        public RequestMdcFilter requestMdcFilter() {
                return new RequestMdcFilter();
        }

        public RequestBodyCachingFilter requestBodyCachingFilter() {
                return new RequestBodyCachingFilter();
        }

        public AuthenticatedUserMdcFilter authenticatedUserMdcFilter() {
                return new AuthenticatedUserMdcFilter();
        }

        @Bean
        public RefreshAwareBearerTokenResolver refreshAwareBearerTokenResolver() {
                return new RefreshAwareBearerTokenResolver();
        }

        @Bean
        public JwtPrincipalAuthenticationConverter jwtPrincipalAuthenticationConverter() {
                return new JwtPrincipalAuthenticationConverter();
        }

        @Bean
        public JwtDecoder jwtDecoder() {
                SecretKey key = resolveSecretKey(jwtSecret);
                NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                                .macAlgorithm(MacAlgorithm.HS256)
                                .build();

                JwtTimestampValidator timestampValidator = new JwtTimestampValidator(
                                Duration.ofSeconds(jwtClockSkewSeconds));
                OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience().contains(jwtAudience)
                                ? OAuth2TokenValidatorResult.success()
                                : OAuth2TokenValidatorResult.failure(new OAuth2Error(
                                                "invalid_token",
                                                "JWT audience does not include expected audience",
                                                null));

                List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>(List.of(
                                JwtValidators.createDefaultWithIssuer(jwtIssuer),
                                timestampValidator,
                                audienceValidator));
                OAuth2TokenValidator<Jwt> standard = new DelegatingOAuth2TokenValidator<>(validators);
                decoder.setJwtValidator(jwt -> {
                        // Delegating validators aggregate all failures; account I/O must only run
                        // after issuer, audience and timestamp checks have succeeded.
                        var result = standard.validate(jwt);
                        return result.hasErrors() ? result : userAccessTokenValidator.validate(jwt);
                });
                return decoder;
        }

        private SecretKey resolveSecretKey(String secret) {
                byte[] keyBytes;
                try {
                        keyBytes = Decoders.BASE64.decode(secret);
                        if (keyBytes.length < 32) {
                                keyBytes = secret.getBytes(StandardCharsets.UTF_8);
                        }
                } catch (RuntimeException ignored) {
                        keyBytes = secret.getBytes(StandardCharsets.UTF_8);
                }
                return Keys.hmacShaKeyFor(keyBytes);
        }
}
