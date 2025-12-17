package com.java.bukae.security.jwt;

import com.java.bukae.security.principal.UserPrincipal;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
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

    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        this.jwtParser = Jwts.parser().verifyWith(key).build();
    }

    public String generateAccessToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        return createToken(userPrincipal, accessTokenExpirationMs, true);
    }

    public String generateRefreshToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        return createToken(userPrincipal, refreshTokenExpirationMs, false);
    }

    private String createToken(UserPrincipal user, long expirationMs, boolean includeClaims) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMs);

        JwtBuilder builder = Jwts.builder()
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key);

        if (includeClaims) {
            Collection<? extends GrantedAuthority> authorities = user.getAuthorities();
            if (authorities != null && !authorities.isEmpty()) {
                String roles = authorities.stream()
                        .map(GrantedAuthority::getAuthority)
                        .collect(Collectors.joining(","));
                builder.claim("roles", roles);
            }
            builder.claim("email", user.getEmail());
        }

        return builder.compact();
    }

    /**
     * Access Token의 Payload를 파싱하여 인증 객체 생성 (DB 조회 X)
     */
    public Authentication getAuthentication(String token) {
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();

        String userId = claims.getSubject();
        String email = claims.get("email", String.class);
        String roles = claims.get("roles", String.class);

        // [안전 장치] roles가 null 이거나 비어있을 경우 빈 리스트 반환 (NPE 방지)
        Collection<? extends GrantedAuthority> authorities;
        if (roles == null || roles.isBlank()) {
            authorities = Collections.emptyList();
        } else {
            authorities = Arrays.stream(roles.split(","))
                    .map(SimpleGrantedAuthority::new)
                    .collect(Collectors.toList());
        }

        UserPrincipal principal = new UserPrincipal(
                UUID.fromString(userId),
                email,
                authorities,
                null
        );

        return new UsernamePasswordAuthenticationToken(principal, token, authorities);
    }

    public UUID getUserIdFromJWT(String token) {
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();
        return UUID.fromString(claims.getSubject());
    }

    public boolean validateToken(String token) {
        try {
            jwtParser.parseSignedClaims(token);
            return true;
        } catch (SecurityException | MalformedJwtException e) {
            log.warn("[JWT] 잘못된 서명: {}", e.getMessage());
        } catch (ExpiredJwtException e) {
            log.warn("[JWT] 만료된 토큰");
        } catch (UnsupportedJwtException e) {
            log.warn("[JWT] 지원되지 않는 형식");
        } catch (IllegalArgumentException e) {
            log.warn("[JWT] 잘못된 토큰");
        }
        return false;
    }
}