package com.java.bukae.security.jwt;

import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.security.authstate.AuthStateCoordinator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
public class UserAccessTokenValidator implements OAuth2TokenValidator<Jwt> {

    private final UserRepository userRepository;
    private final AuthStateCoordinator authState;

    @Autowired
    public UserAccessTokenValidator(UserRepository users, ObjectProvider<AuthStateCoordinator> coordinator,
            @org.springframework.beans.factory.annotation.Value("${app.auth-state.enabled:false}") boolean enabled) {
        this.userRepository = users;
        this.authState = coordinator.getIfAvailable();
        if (enabled && this.authState == null) throw new IllegalStateException("Auth state coordinator is required");
    }

    public UserAccessTokenValidator(UserRepository users) {
        this.userRepository = users;
        this.authState = null;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        UUID userId;
        try {
            userId = UUID.fromString(jwt.getSubject());
        } catch (RuntimeException exception) {
            return failure("JWT subject must be a user UUID");
        }

        Instant issuedAt = jwt.getIssuedAt();
        if (issuedAt == null) {
            return failure("JWT issued-at claim is required");
        }

        if (authState != null && authState.enabled()) {
            com.java.bukae.security.authstate.AuthStateStore.Snapshot state;
            try { state = authState.read(userId); }
            catch (com.java.bukae.security.authstate.AuthStateUnavailableException exception) {
                // AuthenticationServiceException is rethrown by the default bearer failure handler.
                // An OAuth2 failure reaches our entry point and preserves operational 503 semantics.
                throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException(
                        new OAuth2Error("temporarily_unavailable", "Account access verification unavailable", null), exception);
            }
            if (!"ACTIVE".equals(state.status())) return failure("user is not active");
            if (state.revokedAt() != null && !issuedAt.isAfter(state.revokedAt())) {
                return failure("JWT was issued before access revocation");
            }
            return OAuth2TokenValidatorResult.success();
        }

        Optional<UserRepository.UserAccessState> accessState;
        try {
            accessState = userRepository.findAccessState(userId);
        } catch (RuntimeException exception) {
            return failure("user access state lookup failed");
        }
        if (accessState.isEmpty()) {
            return failure("user access state was not found");
        }

        UserRepository.UserAccessState state = accessState.get();
        if (state.getStatus() != UserStatus.ACTIVE) {
            return failure("user is not active");
        }

        Instant accessRevokedAt = state.getAccessRevokedAt();
        if (accessRevokedAt != null && !issuedAt.isAfter(accessRevokedAt)) {
            return failure("JWT was issued before access revocation");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }
}
