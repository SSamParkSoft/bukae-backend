package com.java.bukae.security.jwt;

import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class UserAccessTokenValidator implements OAuth2TokenValidator<Jwt> {

    private final UserRepository userRepository;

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
