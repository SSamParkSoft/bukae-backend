package com.java.bukae.security.jwt;

import com.java.bukae.security.CustomUserDetailsService;
import com.java.bukae.security.oauth.CustomOAuth2User;
import com.java.bukae.user.entity.User;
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
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Date;
import java.util.UUID;
import java.util.stream.Collectors;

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

    private final CustomUserDetailsService customUserDetailsService;

    private SecretKey key;
    private JwtParser jwtParser;

    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        this.jwtParser = Jwts.parser().verifyWith(key).build();
    }

    /**
     * [High-Level] Access Token 생성 (Authentication 객체 기반)
     * - 이메일 로그인(User)과 소셜 로그인(CustomOAuth2User) 모두 처리
     */
    public String generateAccessToken(Authentication authentication) {
        Object principal = authentication.getPrincipal();

        UUID userId;
        String email;
        Collection<? extends GrantedAuthority> authorities;

        if (principal instanceof User user) {
            userId = user.getId();
            email = user.getEmail();
            authorities = user.getAuthorities();
        } else if (principal instanceof CustomOAuth2User oauthUser) {
            userId = oauthUser.getUser().getId();
            email = oauthUser.getUser().getEmail();
            authorities = oauthUser.getAuthorities();
        } else {
            throw new IllegalArgumentException("지원하지 않는 인증 타입입니다: " + principal.getClass());
        }

        return createAccessToken(userId, email, authorities);
    }

    /**
     * [High-Level] Refresh Token 생성 (Authentication 객체 기반)
     */
    public String generateRefreshToken(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        UUID userId;

        if (principal instanceof User user) {
            userId = user.getId();
        } else if (principal instanceof CustomOAuth2User oauthUser) {
            userId = oauthUser.getUser().getId();
        } else {
            throw new IllegalArgumentException("지원하지 않는 인증 타입입니다.");
        }

        return createRefreshToken(userId);
    }

    /**
     * [Low-Level] Access Token 생성 (직접 호출 가능)
     */
    public String createAccessToken(UUID userId, String email, Collection<? extends GrantedAuthority> authorities) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + accessTokenExpirationMs);

        JwtBuilder builder = Jwts.builder()
                .subject(email)
                .issuedAt(now)
                .expiration(expiryDate)
                .claim("id", userId.toString())
                .signWith(key);

        if (authorities != null) {
            builder.claim("roles", authorities.stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toList()));
        }

        return builder.compact();
    }

    /**
     * [Low-Level] Refresh Token 생성 (직접 호출 가능)
     * - 메서드 이름을 createRefreshTokenFromId -> createRefreshToken으로 변경하여 통일
     */
    public String createRefreshToken(UUID userId) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + refreshTokenExpirationMs);

        return Jwts.builder()
                .subject(userId.toString())
                .claim("id", userId.toString())
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key)
                .compact();
    }

    // ... (getAuthentication, validateToken 등 나머지 검증 로직은 기존과 동일) ...
    public Authentication getAuthentication(String token) {
        UUID userId = getUserIdFromJWT(token);
        UserDetails userDetails = customUserDetailsService.loadUserById(userId);
        return new UsernamePasswordAuthenticationToken(userDetails, token, userDetails.getAuthorities());
    }

    public UUID getUserIdFromJWT(String token) {
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();
        return UUID.fromString(claims.get("id", String.class));
    }

    public boolean validateToken(String token) {
        try {
            jwtParser.parseSignedClaims(token);
            return true;
        } catch (io.jsonwebtoken.security.SecurityException | MalformedJwtException e) {
            log.warn("Invalid JWT signature.");
        } catch (ExpiredJwtException e) {
            log.warn("Expired JWT token.");
        } catch (UnsupportedJwtException e) {
            log.warn("Unsupported JWT token.");
        } catch (IllegalArgumentException e) {
            log.warn("JWT claims string is empty.");
        }
        return false;
    }
}