package com.java.bukae.config;

import com.java.bukae.security.JwtAccessDeniedHandler;
import com.java.bukae.security.JwtAuthenticationEntryPoint;
import com.java.bukae.security.JwtAuthenticationFilter;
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

import java.util.List;

/**
 * Spring Security 핵심 설정 클래스
 * - JWT 필터 등록, CORS, 예외 처리, URL별 권한 관리 등을 담당합니다.
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationEntryPoint unauthorizedHandler; // 401 에러 처리
    private final JwtAccessDeniedHandler accessDeniedHandler;      // 403 에러 처리
    private final JwtAuthenticationFilter jwtAuthenticationFilter; // JWT 토큰 검증 필터

    /**
     * 비밀번호 암호화 빈 (BCrypt 방식)
     * 회원가입 시 비밀번호를 암호화하거나, 로그인 시 비밀번호를 비교할 때 사용됩니다.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 인증 관리자 (AuthenticationManager) 빈 등록
     * 로그인 로직(AuthService)에서 authenticate() 메소드를 호출할 때 사용됩니다.
     */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    /**
     * HTTP 보안 필터 체인 설정
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // 1. CSRF 비활성화 (Rest API 서버는 Stateless하므로 보통 비활성화)
                .csrf(AbstractHttpConfigurer::disable)
                
                // 2. CORS 설정 적용
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                
                // 3. 예외 처리 핸들러 등록 (401, 403)
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(unauthorizedHandler)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                
                // 4. 세션 설정 (JWT를 쓰므로 STATELESS로 설정 - 중요!)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                
                // 5. URL별 접근 권한 관리
                .authorizeHttpRequests(auth -> auth
                        // ==========================================================
                        // [주의] 현재는 개발 편의를 위해 모든 요청을 허용해 둔 상태입니다.
                        // 운영 배포 전에는 반드시 아래 주석을 해제하고 .permitAll()을 제한하세요!
                        // ==========================================================
                        // .requestMatchers("/api/auth/**", "/swagger-ui/**", "/v3/api-docs/**").permitAll() // 로그인, 문서는 통과
                        // .anyRequest().authenticated() // 나머지는 무조건 인증 필요
                        .anyRequest().permitAll() // [개발용] 모든 문 열어둠 🔓
                )
                
                // 6. JWT 필터를 ID/PW 인증 필터 앞에 추가
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * CORS 설정 (Cross-Origin Resource Sharing)
     * 프론트엔드(localhost:3000)에서 백엔드 API를 호출할 수 있도록 허용합니다.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // [중요] 배포 시 프론트엔드 도메인(https://bukae.com 등)을 추가해야 함
        configuration.setAllowedOrigins(List.of("http://localhost:3000"));
        
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true); // 쿠키/인증 헤더 포함 허용
        configuration.addExposedHeader("Authorization"); // 클라이언트가 Auth 헤더를 읽을 수 있게 허용

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}