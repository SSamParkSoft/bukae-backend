package com.java.bukae.security.jwt;

import com.java.bukae.security.principal.UserPrincipal;
import org.springframework.core.convert.converter.Converter;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Converts a validated Resource Server JWT into the principal shape used by existing controllers.
 */
public class JwtPrincipalAuthenticationConverter implements Converter<Jwt, UsernamePasswordAuthenticationToken> {

    @Override
    public UsernamePasswordAuthenticationToken convert(@NonNull Jwt jwt) {
        UUID userId = parseUserId(jwt);
        String email = jwt.getClaimAsString("email");
        Collection<SimpleGrantedAuthority> authorities = extractAuthorities(jwt);

        // Keep UserPrincipal during the Resource Server migration.
        // Controllers already depend on @AuthenticationPrincipal UserPrincipal; changing that surface is a separate refactor.
        UserPrincipal principal = UserPrincipal.createFromToken(userId, email, authorities);
        return new UsernamePasswordAuthenticationToken(principal, jwt, authorities);
    }

    private UUID parseUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (RuntimeException exception) {
            throw new BadJwtException("JWT subject must be a user UUID");
        }
    }

    private Collection<SimpleGrantedAuthority> extractAuthorities(Jwt jwt) {
        List<String> roleValues = new ArrayList<>();
        Object rolesClaim = jwt.getClaims().get("roles");

        if (rolesClaim instanceof Collection<?> values) {
            for (Object value : values) {
                if (value != null && !value.toString().isBlank()) {
                    roleValues.add(value.toString().trim());
                }
            }
        } else if (rolesClaim instanceof String rolesText && !rolesText.isBlank()) {
            // Legacy access tokens used a comma-separated roles claim. Remove this after the old access-token TTL is gone.
            for (String role : rolesText.split(",")) {
                if (!role.isBlank()) {
                    roleValues.add(role.trim());
                }
            }
        }

        return roleValues.stream()
                .map(role -> role.startsWith("ROLE_") ? role : "ROLE_" + role)
                .distinct()
                .map(SimpleGrantedAuthority::new)
                .toList();
    }
}
