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
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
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
 * [Spring Security 설정 - Production Level]
 * <p>
 * 인증(Authentication)과 인가(Authorization)를 담당하는 핵심 설정 클래스입니다.
 * JWT 기반의 Stateless 아키텍처와 OAuth2 소셜 로그인을 통합하여 구성되었습니다.
 * </p>
 */
@Slf4j
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationEntryPoint unauthorizedHandler;
    private final JwtAccessDeniedHandler accessDeniedHandler;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    // OAuth2 Components
    private final CustomOAuth2UserService customOAuth2UserService;
    private final OAuth2SuccessHandler oAuth2SuccessHandler;
    private final OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    private final HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;

    // [운영] CORS 허용 도메인을 환경변수나 프로퍼티로 관리하는 것이 좋습니다.
    @Value("${app.cors.allowed-origins:http://localhost:3000,https://bukae.co.kr,https://www.bukae.co.kr}")
    private List<String> allowedOrigins;

    /**
     * [비밀번호 암호화 빈 등록]
     * 소셜 로그인 외에 관리자 계정 생성이나 추후 자체 회원가입 도입을 대비해 필수적으로 등록해야 합니다.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        log.info("Applying Security Configuration...");

        http
                // =========================================================
                // 1. 기본 설정 (Stateless & JWT)
                // =========================================================
                .httpBasic(AbstractHttpConfigurer::disable) // UI가 없는 REST API 이므로 비활성화
                .formLogin(AbstractHttpConfigurer::disable) // 기본 폼 로그인 비활성화
                .csrf(AbstractHttpConfigurer::disable)      // CSRF 비활성화 (JWT 사용 시 쿠키 세션을 사용하지 않으므로 안전)
                .cors(cors -> cors.configurationSource(corsConfigurationSource())) // CORS 설정 적용

                // H2 Console 허용 (X-Frame-Options: SAME ORIGIN)
                .headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin))

                // 세션 관리: STATELESS (서버가 세션을 기억하지 않음)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // =========================================================
                // 2. 예외 처리 (Exception Handling)
                // =========================================================
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(unauthorizedHandler) // 401: 인증되지 않은 사용자
                        .accessDeniedHandler(accessDeniedHandler)      // 403: 권한이 없는 사용자
                )

                // =========================================================
                // 3. 요청 권한 관리 (Authorization)
                // =========================================================
                .authorizeHttpRequests(auth -> auth
                        // 정적 리소스 (images, js, css 등)는 보안 필터링 제외
                        .requestMatchers(PathRequest.toStaticResources().atCommonLocations()).permitAll()

                        // Swagger 및 시스템 모니터링
                        .requestMatchers(
                                "/h2-console/**",
                                "/favicon.ico",
                                "/error",
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs/**"
                        ).permitAll()

                        // 공개 API
                        .requestMatchers(
                                "/api/v1/auth/**",  // 로그인, 토큰 재발급 등
                                "/oauth2/**",       // 소셜 로그인 진입점
                                "/ws/**",           // 웹소켓 연결 (Handshake)
                                "/"                 // 헬스체크용 Root
                        ).permitAll()

                        // Actuator Health Check (AWS 로드밸런서가 호출)
                        .requestMatchers("/actuator/health").permitAll()

                        // 관리자 영역
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")

                        // 그 외 모든 요청은 인증 필요
                        .anyRequest().authenticated()
                )

                // =========================================================
                // 4. OAuth2 로그인 설정
                // =========================================================
                .oauth2Login(oauth2 -> oauth2
                        // 로그인 페이지 커스텀 (프론트엔드로 리다이렉트하거나 직접 설정 가능)
                        // 여기서는 백엔드 엔드포인트만 정의
                        .authorizationEndpoint(endpoint -> endpoint
                                .baseUri("/oauth2/authorization")
                                // 세션 대신 쿠키에 Authorization Request 저장
                                .authorizationRequestRepository(httpCookieOAuth2AuthorizationRequestRepository)
                        )
                        // 리소스 서버(Google, Kakao)로부터 유저 정보를 가져오는 서비스
                        .userInfoEndpoint(userInfo -> userInfo.userService(customOAuth2UserService))
                        // 성공/실패 핸들러 등록
                        .successHandler(oAuth2SuccessHandler)
                        .failureHandler(oAuth2FailureHandler)
                )

                // =========================================================
                // 5. 커스텀 필터 등록
                // =========================================================
                // UsernamePasswordAuthenticationFilter 이전에 JWT 인증 필터 실행
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * [CORS 설정]
     * 프론트엔드 도메인에서의 요청을 허용합니다.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // 환경변수 또는 프로퍼티에서 도메인 리스트를 가져옵니다.
        configuration.setAllowedOrigins(allowedOrigins);

        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));

        // Credentials(쿠키/인증헤더) 허용 시 AllowedOrigins에 와일드카드('*') 사용 불가
        configuration.setAllowCredentials(true);

        // 클라이언트가 응답 헤더에서 토큰을 읽을 수 있도록 허용
        configuration.setExposedHeaders(List.of("Authorization", "Set-Cookie"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}