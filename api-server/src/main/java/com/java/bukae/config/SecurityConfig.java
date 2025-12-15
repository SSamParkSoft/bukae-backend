package com.java.bukae.config;

import com.java.bukae.security.handler.OAuth2SuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.security.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationEntryPoint unauthorizedHandler;
    private final JwtAccessDeniedHandler accessDeniedHandler;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CustomOAuth2UserService customOAuth2UserService;
    private final OAuth2SuccessHandler oAuth2SuccessHandler;

    /**
     * [1. 정적 리소스 및 H2 Console 예외 처리]
     * 개발 단계에서는 보안 필터를 거치지 않는 것이 성능/디버깅 면에서 유리합니다.
     * 아예 보안 검사 대상에서 제외(Ignore) 시킵니다.
     */
    @Bean
    public WebSecurityCustomizer webSecurityCustomizer() {
        return (web) -> web.ignoring()
                .requestMatchers(PathRequest.toStaticResources().atCommonLocations()) // css, js, images 등
                .requestMatchers("/h2-console/**", "/favicon.ico", "/error", "/swagger-ui/**", "/v3/api-docs/**");
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // [기본 설정 비활성화]
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable)

                // [CORS 설정]
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))

                // [H2 Console iframe 허용] (ignoring을 했지만, 혹시 모를 방어 코드)
                .headers(headers -> headers
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
                )

                // [세션 설정] (Stateless)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )

                // [예외 처리]
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(unauthorizedHandler)
                        .accessDeniedHandler(accessDeniedHandler)
                )

                // [요청 권한 관리]
                .authorizeHttpRequests(auth -> auth
                        // 1. 인증 불필요 경로 (API)
                        .requestMatchers(
                                "/api/v1/auth/**",  // 로그인/토큰 재발급
                                "/oauth2/**",       // 소셜 로그인 리다이렉트
                                "/ws/**",           // 웹소켓 핸드쉐이크
                                "/actuator/**"      // 헬스 체크
                        ).permitAll()

                        // 2. 관리자 전용 (예시)
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")

                        // 3. 그 외 모든 요청 인증 필요
                        .anyRequest().authenticated()
                )

                // [OAuth2 설정]
                .oauth2Login(oauth2 -> oauth2
                        .userInfoEndpoint(userInfo -> userInfo.userService(customOAuth2UserService))
                        .successHandler(oAuth2SuccessHandler)
                )

                // [JWT 필터]
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * [2. 개발 친화적 CORS 설정]
     * 프론트엔드 포트가 변경되거나, 모바일 디버깅 등을 위해 패턴을 와일드카드(*)에 가깝게 엽니다.
     * 주의: 배포 시에는 구체적인 도메인으로 변경해야 합니다.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // setAllowedOrigins("*") 대신 Patterns를 쓰면 credentials(true)와 함께 사용 가능
        configuration.setAllowedOriginPatterns(List.of("*"));

        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true); // 쿠키/인증정보 포함 허용
        configuration.addExposedHeader("Authorization");

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}