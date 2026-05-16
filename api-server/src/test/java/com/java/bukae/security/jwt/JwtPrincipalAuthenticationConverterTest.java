package com.java.bukae.security.jwt;

import com.java.bukae.security.principal.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtPrincipalAuthenticationConverterTest {

    private final JwtPrincipalAuthenticationConverter converter = new JwtPrincipalAuthenticationConverter();

    @Test
    void convert_shouldBuildUserPrincipalFromStructuredRoles() {
        UUID userId = UUID.randomUUID();
        Jwt jwt = jwt(userId, "user@test.com", List.of("ROLE_USER", "ADMIN"));

        UsernamePasswordAuthenticationToken authentication = converter.convert(jwt);

        assertThat(authentication.getPrincipal()).isInstanceOf(UserPrincipal.class);
        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        assertThat(principal.getId()).isEqualTo(userId);
        assertThat(principal.getEmail()).isEqualTo("user@test.com");
        assertThat(authentication.getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void convert_shouldSupportLegacyCommaSeparatedRoles() {
        UUID userId = UUID.randomUUID();
        Jwt jwt = jwt(userId, "legacy@test.com", "ROLE_USER,ADMIN");

        UsernamePasswordAuthenticationToken authentication = converter.convert(jwt);

        assertThat(authentication.getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void convert_shouldRejectNonUuidSubject() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject("not-a-uuid")
                .claim("email", "user@test.com")
                .claim("roles", List.of("USER"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();

        assertThatThrownBy(() -> converter.convert(jwt))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("subject");
    }

    private Jwt jwt(UUID userId, String email, Object roles) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject(userId.toString())
                .claim("email", email)
                .claim("roles", roles)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
    }
}
