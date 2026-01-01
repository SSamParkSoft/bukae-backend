package com.java.bukae.security.jwt;

import com.java.bukae.security.principal.UserPrincipal;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * [JWT 컴포넌트 - 보안 및 인증 핵심]
 * 역할: 토큰 발급, 파싱, 유효성 검증 및 인증 객체(Authentication) 변환
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Value("${app.jwt.access-token-expiration-ms}")
    private long accessTokenExpirationMs;

    @Value("${app.jwt.refresh-token-expiration-ms}")
    private long refreshTokenExpirationMs;

    private SecretKey key;
    private JwtParser jwtParser;

    /**
     * 시크릿 키 초기화 및 파서 설정
     * [QC] HMAC-SHA SHA-256 알고리즘은 최소 256비트(32바이트) 이상의 키가 필요합니다.
     */
    @PostConstruct
    public void init() {
        byte[] keyBytes = jwtSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            log.error("🚨 [JWT] 시크릿 키의 길이가 너무 짧습니다. 최소 32바이트 이상이어야 합니다.");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
        this.jwtParser = Jwts.parser().verifyWith(key).build();
    }

    /**
     * Access Token 생성: 권한 정보를 포함하여 서버의 Stateless 인가를 가능하게 함
     */
    public String generateAccessToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        return createToken(userPrincipal, accessTokenExpirationMs, true);
    }

    /**
     * Refresh Token 생성: RTR 재발급 용도로만 사용되므로 클레임을 최소화하여 보안성 향상
     */
    public String generateRefreshToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        return createToken(userPrincipal, refreshTokenExpirationMs, false);
    }

    /**
     * 내부 토큰 빌더
     */
    private String createToken(UserPrincipal user, long expirationMs, boolean includeClaims) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMs);

        JwtBuilder builder = Jwts.builder()
                .subject(user.getId().toString()) // UUID PK 저장
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key);

        if (includeClaims) {
            // 권한 정보(Role) 주입: "ROLE_USER,ROLE_ADMIN" 형태
            String roles = user.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.joining(","));

            builder.claim("roles", roles);
            builder.claim("email", user.getEmail());
        }

        return builder.compact();
    }

    /**
     * 토큰 복호화 및 인증 객체 생성
     * [Optimization] DB 조회 없이 토큰 내 Payload 정보를 활용하여 Principal 구성
     */
    public Authentication getAuthentication(String token) {
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();

        UUID userId = UUID.fromString(claims.getSubject());
        String email = claims.get("email", String.class);
        String roles = claims.get("roles", String.class);

        // 권한 정보 복원
        Collection<? extends GrantedAuthority> authorities = (roles == null || roles.isBlank())
                ? Collections.emptyList()
                : Arrays.stream(roles.split(","))
                        .map(SimpleGrantedAuthority::new)
                        .collect(Collectors.toList());

        // UserPrincipal 재구성 (Stateless)
        UserPrincipal principal = UserPrincipal.createFromToken(userId, email, authorities);

        return new UsernamePasswordAuthenticationToken(principal, "", authorities);
    }

    /**
     * 토큰에서 사용자 식별자(UUID)만 추출
     */
    public UUID getUserIdFromJWT(String token) {
        String subject = jwtParser.parseSignedClaims(token).getPayload().getSubject();
        return UUID.fromString(subject);
    }

    /**
     * 토큰 정밀 검증
     * <p>
     * 토큰의 서명, 만료 여부, 형식 등을 검증합니다.
     * 유효하지 않은 경우 구체적인 예외(JwtException 계열)를 던져 필터에서 원인을 파악할 수 있게 합니다.
     * </p>
     *
     * @param token 검증할 JWT 토큰 문자열
     * @throws io.jsonwebtoken.JwtException 토큰이 유효하지 않은 경우 발생
     */
    public void validateToken(String token) {
        try {
            jwtParser.parseSignedClaims(token);
        } catch (SignatureException e) {
            log.warn("🚨 [JWT-Invalid] 서명이 일치하지 않는 토큰입니다. (위변조 위험)");
            throw e;
        } catch (MalformedJwtException e) {
            log.warn("🚨 [JWT-Invalid] 손상된 형식의 토큰입니다.");
            throw e;
        } catch (ExpiredJwtException e) {
            log.debug("⏰ [JWT-Expired] 만료된 토큰입니다. (Refresh Token 요청 필요)");
            throw e; // 만료는 자주 발생하는 정상 흐름이므로 debug 레벨 권장
        } catch (UnsupportedJwtException e) {
            log.warn("🚨 [JWT-Unsupported] 지원되지 않는 형식의 토큰입니다.");
            throw e;
        } catch (IllegalArgumentException e) {
            log.warn("🚨 [JWT-Empty] 토큰 값이 비어있거나 null 입니다.");
            throw e;
        }
    }
}