package com.java.bukae.security.jwt;

import com.java.bukae.security.principal.UserPrincipal;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * [JWT 컴포넌트 - 보안 및 인증 핵심]
 * 역할: Access Token 발급.
 * <p>
 * 토큰 검증과 Authentication 변환은 Spring Security Resource Server의 JwtDecoder와 Converter가 담당한다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Value("${app.jwt.access-token-expiration-ms}")
    private long accessTokenExpirationMs;

    @Value("${app.jwt.issuer}")
    private String issuer;

    @Value("${app.jwt.audience}")
    private String audience;

    private SecretKey key;

    /**
     * 시크릿 키 초기화.
     * [QC] HMAC SHA-256 알고리즘은 최소 256비트(32바이트) 이상의 키가 필요합니다.
     */
    @PostConstruct
    public void init() {
        byte[] keyBytes = resolveSecretBytes(jwtSecret);
        if (keyBytes.length < 32) {
            log.error("🚨 [JWT] 시크릿 키의 길이가 너무 짧습니다. 최소 32바이트 이상이어야 합니다.");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
    }

    /**
     * Access Token 생성: 권한 정보를 포함하여 서버의 Stateless 인가를 가능하게 함
     */
    public String generateAccessToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        return createAccessToken(userPrincipal, accessTokenExpirationMs);
    }

    /**
     * Resource Server 검증에 필요한 표준 클레임과 권한 클레임을 함께 발급한다.
     */
    private String createAccessToken(UserPrincipal user, long expirationMs) {
        Instant now = Instant.now();
        Date issuedAt = Date.from(now);
        Date expiryDate = Date.from(now.plusMillis(expirationMs));

        JwtBuilder builder = Jwts.builder()
                .issuer(issuer)
                .subject(user.getId().toString()) // UUID PK 저장
                .audience().add(audience).and()
                .id(UUID.randomUUID().toString())
                .issuedAt(issuedAt)
                .notBefore(issuedAt)
                .expiration(expiryDate)
                .signWith(key, Jwts.SIG.HS256);

        List<String> roles = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .distinct()
                .toList();

        builder.claim("roles", roles);
        builder.claim("email", user.getEmail());

        return builder.compact();
    }

    private byte[] resolveSecretBytes(String secret) {
        try {
            byte[] decoded = io.jsonwebtoken.io.Decoders.BASE64.decode(secret);
            if (decoded.length >= 32) {
                return decoded;
            }
        } catch (RuntimeException ignored) {
            // Non-base64 secrets are treated as raw UTF-8 bytes for backward-compatible deployments.
        }
        return secret.getBytes(StandardCharsets.UTF_8);
    }
}
