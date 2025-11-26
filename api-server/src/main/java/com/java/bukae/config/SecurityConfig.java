package com.java.bukae.config;

import com.java.bukae.security.CustomUserDetailsService;
import com.java.bukae.security.JwtAccessDeniedHandler;
import com.java.bukae.security.JwtAuthenticationEntryPoint;
import com.java.bukae.security.JwtAuthenticationFilter;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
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

/**
 * Spring Security 설정을 담당하는 클래스입니다.
 * JWT 기반의 인증/인가 시스템을 구축하기 위한 전반적인 설정을 정의합니다.
 */
@Configuration // Spring 설정 클래스임을 나타냅니다.
@EnableWebSecurity // Spring Security를 활성화하고 웹 보안을 구성합니다.
@RequiredArgsConstructor // final 필드에 대한 생성자를 자동으로 생성합니다.
public class SecurityConfig {

    private final CustomUserDetailsService customUserDetailsService; // 사용자 정보 로드 서비스 주입
    private final JwtAuthenticationEntryPoint unauthorizedHandler; // 401 Unauthorized 응답 처리 핸들러 주입
    private final JwtAccessDeniedHandler accessDeniedHandler; // 403 Forbidden 응답 처리 핸들러 주입
    private final JwtAuthenticationFilter jwtAuthenticationFilter; // JWT 토큰 검증 필터 주입

    /**
     * 비밀번호를 암호화하는 데 사용될 PasswordEncoder를 빈으로 등록합니다.
     * BCryptPasswordEncoder는 강력한 해시 함수를 사용하여 비밀번호를 안전하게 저장합니다.
     * @return PasswordEncoder 구현체
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Spring Security의 AuthenticationManager를 빈으로 등록합니다.
     * AuthenticationManager는 사용자 인증을 처리하는 핵심 서비스입니다.
     * @param authenticationConfiguration 인증 설정을 제공하는 객체
     * @return AuthenticationManager 구현체
     * @throws Exception 인증 설정 중 발생할 수 있는 예외
     */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    /**
     * HTTP 보안 설정을 정의하는 SecurityFilterChain을 구성합니다.
     * 체인에 따라 요청이 처리되는 방식을 결정합니다.
     * @param http HttpSecurity 설정 객체
     * @return 구성된 SecurityFilterChain
     * @throws Exception 보안 설정 중 발생할 수 있는 예외
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // CORS(Cross-Origin Resource Sharing) 설정
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                // CSRF(Cross-Site Request Forgery) 보호 기능을 비활성화합니다. (Stateless REST API 에서는 일반적으로 필요 없음)
                .csrf(AbstractHttpConfigurer::disable)
                // 예외 처리 설정을 정의합니다.
                .exceptionHandling(exception -> exception
                        // 인증되지 않은 사용자가 보호된 리소스에 접근할 때 사용할 핸들러를 지정합니다.
                        .authenticationEntryPoint(unauthorizedHandler)
                        // 인증은 되었지만 권한이 없는 사용자가 보호된 리소스에 접근할 때 사용할 핸들러를 지정합니다.
                        .accessDeniedHandler(accessDeniedHandler)
                )
                // 세션 관리 정책을 정의합니다.
                .sessionManagement(session -> session
                        // 세션을 사용하지 않는 Stateless 방식을 설정하여 JWT 기반 인증의 이점을 활용합니다.
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                // URL 별 접근 권한을 설정합니다.
                .authorizeHttpRequests(auth -> auth
                        // 개발 단계에서는 모든 경로에 대해 인증 없이 접근을 허용합니다.
                        .anyRequest().permitAll()
                );

        // UsernamePasswordAuthenticationFilter 이전에 JwtAuthenticationFilter를 추가하여
        // JWT 토큰 기반의 인증이 먼저 수행되도록 설정합니다.
        http.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build(); // HttpSecurity 설정을 기반으로 SecurityFilterChain을 빌드하여 반환합니다.
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of("http://localhost:3000"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.addAllowedHeader("*");
        configuration.setAllowCredentials(true);
        configuration.addExposedHeader("Authorization");

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
