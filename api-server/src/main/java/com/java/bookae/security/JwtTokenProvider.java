package com.java.bookae.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Collection;
import java.util.Date;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * JWT 토큰의 생성, 유효성 검증 및 정보 추출을 담당하는 유틸리티 클래스.
 * Spring Security와 연동하여 사용자 인증 과정에서 JWT를 활용합니다.
 */
@Slf4j // Lombok을 사용하여 로깅을 위한 'log' 객체를 자동 생성합니다.
@Component // Spring 컨테이너에 의해 관리되는 빈으로 등록합니다.
@RequiredArgsConstructor // final 필드에 대한 생성자를 자동으로 생성합니다.
public class JwtTokenProvider {

    // application.properties에서 JWT 비밀 키를 주입받습니다.
    @Value("${app.jwt.secret}")
    private String jwtSecret;

    // application.properties에서 Access Token의 만료 시간을 주입받습니다. (밀리초 단위)
    @Value("${app.jwt.access-token-expiration-ms}")
    private long accessTokenExpirationMs;

    // application.properties에서 Refresh Token의 만료 시간을 주입받습니다. (밀리초 단위)
    @Value("${app.jwt.refresh-token-expiration-ms}")
    private long refreshTokenExpirationMs;

    // CustomUserDetailsService를 주입받아 사용자 정보를 로드하는 데 사용합니다.
    private final CustomUserDetailsService customUserDetailsService;

    // JWT 서명에 사용될 비밀 키입니다.
    private SecretKey key;
    // JWT 파싱 및 검증에 사용될 JwtParser 인스턴스입니다. (재사용 가능하도록 초기화)
    private JwtParser jwtParser;

    /**
     * 객체 초기화 시 비밀 키를 설정하고 JwtParser를 빌드합니다.
     * @PostConstruct 어노테이션을 사용하여 빈 생성 후 초기화 작업을 수행합니다.
     */
    @PostConstruct
    public void init() {
        // HMAC-SHA 알고리즘을 사용하여 비밀 키를 생성합니다.
        this.key = Keys.hmacShaKeyFor(jwtSecret.getBytes());
        // 생성된 키로 JWT 파서를 빌드합니다. 이 파서는 토큰 검증에 사용됩니다.
        this.jwtParser = Jwts.parser().verifyWith(key).build();
    }

    /**
     * Access Token을 생성합니다.
     * @param authentication 인증된 사용자 정보 (Principal, Credentials, Authorities 포함)
     * @return 생성된 Access Token 문자열
     */
    public String generateAccessToken(Authentication authentication) {
        // Authentication 객체에서 사용자 엔티티를 가져옵니다.
        com.java.bookae.user.entity.User userPrincipal = (com.java.bookae.user.entity.User) authentication.getPrincipal();
        // 사용자 ID, 이메일, 권한 및 만료 시간을 사용하여 토큰을 생성합니다.
        return generateToken(userPrincipal.getId(), userPrincipal.getEmail(), userPrincipal.getAuthorities(), accessTokenExpirationMs);
    }

    /**
     * Refresh Token을 생성합니다.
     * Refresh Token은 Access Token보다 긴 만료 시간을 가지며, 일반적으로 권한 정보를 포함하지 않습니다.
     * @param authentication 인증된 사용자 정보
     * @return 생성된 Refresh Token 문자열
     */
    public String generateRefreshToken(Authentication authentication) {
        // Authentication 객체에서 사용자 엔티티를 가져옵니다.
        com.java.bookae.user.entity.User userPrincipal = (com.java.bookae.user.entity.User) authentication.getPrincipal();
        // Refresh Token은 권한 정보가 필요 없으므로 null을 전달합니다.
        return generateToken(userPrincipal.getId(), userPrincipal.getEmail(), null, refreshTokenExpirationMs);
    }

    /**
     * JWT 토큰을 실제로 생성하는 내부 메서드입니다.
     * @param userId 토큰에 포함될 사용자 ID
     * @param email 토큰의 Subject (주체)로 사용될 사용자 이메일
     * @param authorities 토큰에 포함될 사용자 권한 목록
     * @param expirationMs 토큰의 만료 시간 (밀리초)
     * @return 생성된 JWT 문자열
     */
    private String generateToken(UUID userId, String email, Collection<? extends GrantedAuthority> authorities, long expirationMs) {
        Date now = new Date(); // 현재 시간
        Date expiryDate = new Date(now.getTime() + expirationMs); // 만료 시간 계산

        // JWT 빌더를 사용하여 토큰을 구성합니다.
        JwtBuilder builder = Jwts.builder()
                .subject(email) // 토큰의 주체(Subject)를 이메일로 설정
                .issuedAt(now) // 토큰 발행 시간
                .expiration(expiryDate) // 토큰 만료 시간
                .claim("id", userId.toString()) // 사용자 ID를 문자열로 변환하여 커스텀 클레임으로 추가
                .signWith(key); // 비밀 키로 토큰 서명 (알고리즘은 키 타입에서 자동 유추)

        // 권한 정보가 있다면 'roles' 클레임으로 추가합니다.
        if (authorities != null && !authorities.isEmpty()) {
            builder.claim("roles", authorities.stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toList()));
        }

        return builder.compact(); // 토큰을 최종적으로 압축하여 문자열로 반환
    }

    /**
     * JWT 토큰으로부터 인증 정보를 추출하여 Spring Security의 Authentication 객체를 반환합니다.
     * @param token JWT 토큰 문자열
     * @return 인증된 사용자 정보가 담긴 Authentication 객체
     */
    public Authentication getAuthentication(String token) {
        // 토큰에서 사용자 ID를 추출합니다.
        UUID userId = getUserIdFromJWT(token);
        // 추출된 ID를 사용하여 CustomUserDetailsService에서 사용자 상세 정보를 로드합니다.
        UserDetails userDetails = customUserDetailsService.loadUserById(userId);
        // UserDetails 객체와 토큰, 권한 정보를 사용하여 UsernamePasswordAuthenticationToken을 생성하여 반환합니다.
        // 이 토큰은 SecurityContextHolder에 저장되어 현재 요청의 인증 정보를 나타냅니다.
        return new UsernamePasswordAuthenticationToken(userDetails, token, userDetails.getAuthorities());
    }

    /**
     * JWT 토큰으로부터 사용자 ID를 추출합니다.
     * @param token JWT 토큰 문자열
     * @return 토큰에 포함된 사용자 ID
     */
    public UUID getUserIdFromJWT(String token) {
        // 미리 빌드된 jwtParser를 사용하여 토큰을 파싱하고 클레임(payload)을 가져옵니다.
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();
        // 'id' 클레임에서 사용자 ID를 문자열로 가져온 후 UUID 객체로 변환하여 반환합니다.
        return UUID.fromString(claims.get("id", String.class));
    }

    /**
     * JWT 토큰의 유효성을 검증합니다.
     * @param token JWT 토큰 문자열
     * @return 토큰이 유효하면 true, 그렇지 않으면 false
     */
    public boolean validateToken(String token) {
        try {
            // jwtParser를 사용하여 토큰을 파싱하고 유효성을 검증합니다.
            // 유효하지 않으면 각 예외가 발생합니다.
            jwtParser.parseSignedClaims(token);
            return true; // 토큰이 유효함
        } catch (io.jsonwebtoken.security.SecurityException | MalformedJwtException e) {
            log.error("유효하지 않은 JWT 서명입니다."); // 토큰 서명이 유효하지 않을 때
        } catch (ExpiredJwtException e) {
            log.error("만료된 JWT 토큰입니다."); // 토큰이 만료되었을 때
        } catch (UnsupportedJwtException e) {
            log.error("지원되지 않는 JWT 토큰입니다."); // 지원되지 않는 형식의 토큰일 때
        } catch (IllegalArgumentException e) {
            log.error("JWT 클레임 문자열이 비어있습니다."); // JWT 클레임이 비어있을 때
        }
        return false; // 토큰이 유효하지 않음
    }
}
