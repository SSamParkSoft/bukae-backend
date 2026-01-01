package com.java.bukae.config;

import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2SuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.security.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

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
        private final JwtAuthenticationFilter jwtAuthenticationFilter;

        private final CustomOAuth2UserService customOAuth2UserService;
        private final OAuth2SuccessHandler oAuth2SuccessHandler;
        private final OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
        private final HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;

        @Value("${app.cors.allowed-origins}")
        private List<String> allowedOrigins;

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
                log.info("🛡️ [SECURITY] Security Filter Chain 초기화");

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
                                                // 정적 리소스
                                                .requestMatchers(PathRequest.toStaticResources().atCommonLocations())
                                                .permitAll()
                                                .requestMatchers("/favicon.ico", "/error").permitAll()

                                                // API 문서
                                                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()

                                                // 인증 관련 엔드포인트
                                                .requestMatchers("/api/v1/auth/login", "/api/v1/auth/refresh")
                                                .permitAll()
                                                .requestMatchers("/oauth2/**", "/").permitAll()

                                                // 헬스체크
                                                .requestMatchers("/actuator/health").permitAll()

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
                                // 6️⃣ JWT 인증 필터 등록
                                // ------------------------------------------------------------------
                                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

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
}
