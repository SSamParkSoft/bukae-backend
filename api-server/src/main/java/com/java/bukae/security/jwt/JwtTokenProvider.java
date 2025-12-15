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
import java.util.Arrays;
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

    private SecretKey key;
    private JwtParser jwtParser;

    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        this.jwtParser = Jwts.parser().verifyWith(key).build();
    }

    // --- 1. 토큰 생성 ---

    public String generateAccessToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        return createToken(userPrincipal, accessTokenExpirationMs, true);
    }

    public String generateRefreshToken(Authentication authentication) {
        UserPrincipal userPrincipal = (UserPrincipal) authentication.getPrincipal();
        // Refresh Token은 권한 정보 제외 (가볍게)
        return createToken(userPrincipal, refreshTokenExpirationMs, false);
    }

    private String createToken(UserPrincipal user, long expirationMs, boolean includeRoles) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMs);

        JwtBuilder builder = Jwts.builder()
                .subject(user.getId().toString()) // Subject = UserID
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key);

        if (includeRoles) {
            String authorities = user.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.joining(","));
            builder.claim("roles", authorities);
            builder.claim("email", user.getEmail());
        }

        return builder.compact();
    }

    // --- 2. 토큰 정보 추출 ---

    /**
     * [Authentication 객체 생성] - Access Token 용
     * DB 조회 없이 토큰의 Claims(Role, Email)만으로 즉시 인증 객체를 만듭니다. (성능 최적화)
     */
    public Authentication getAuthentication(String token) {
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();

        String userId = claims.getSubject();
        String email = claims.get("email", String.class);
        String roles = claims.get("roles", String.class);

        Collection<? extends GrantedAuthority> authorities = Arrays.stream(roles.split(","))
                .filter(role -> !role.trim().isEmpty())
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());

        UserPrincipal principal = new UserPrincipal(
                UUID.fromString(userId),
                email,
                authorities,
                null
        );

        return new UsernamePasswordAuthenticationToken(principal, token, authorities);
    }

    /**
     * [User ID 추출] - Refresh Token 용 (AuthService에서 사용)
     * 단순히 토큰의 Subject(UserID)만 꺼냅니다.
     */
    public UUID getUserIdFromJWT(String token) {
        Claims claims = jwtParser.parseSignedClaims(token).getPayload();
        return UUID.fromString(claims.getSubject());
    }

    // --- 3. 토큰 검증 ---

    public boolean validateToken(String token) {
        try {
            jwtParser.parseSignedClaims(token);
            return true;
        } catch (SecurityException | MalformedJwtException e) {
            log.warn("[JWT] 잘못된 서명: {}", e.getMessage());
        } catch (ExpiredJwtException e) {
            log.warn("[JWT] 만료된 토큰"); // 로그 레벨 조절 가능
        } catch (UnsupportedJwtException e) {
            log.warn("[JWT] 지원되지 않는 형식");
        } catch (IllegalArgumentException e) {
            log.warn("[JWT] 잘못된 토큰");
        }
        return false;
    }
}