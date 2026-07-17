package com.java.bukae.security.jwt;

import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserAccessTokenValidatorTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserRepository.UserAccessState accessState;

    @Test
    void malformedSubject_isRejectedWithoutRepositoryLookup() {
        UserAccessTokenValidator validator = new UserAccessTokenValidator(userRepository);

        var result = validator.validate(jwt("not-a-uuid", Instant.now()));

        assertThat(result.hasErrors()).isTrue();
        verify(userRepository, never()).findAccessState(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void missingIssuedAt_isRejected() {
        UserAccessTokenValidator validator = new UserAccessTokenValidator(userRepository);
        UUID userId = UUID.randomUUID();

        var result = validator.validate(jwt(userId.toString(), null));

        assertThat(result.hasErrors()).isTrue();
        verify(userRepository, never()).findAccessState(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void missingUser_isRejected() {
        UserAccessTokenValidator validator = new UserAccessTokenValidator(userRepository);
        UUID userId = UUID.randomUUID();
        given(userRepository.findAccessState(userId)).willReturn(Optional.empty());

        var result = validator.validate(jwt(userId.toString(), Instant.now()));

        assertThat(result.hasErrors()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = {"BANNED", "WITHDRAWN"})
    void nonActiveUser_isRejected(UserStatus status) {
        UserAccessTokenValidator validator = validatorFor(status, null);
        UUID userId = UUID.randomUUID();
        given(userRepository.findAccessState(userId)).willReturn(Optional.of(accessState));

        var result = validator.validate(jwt(userId.toString(), Instant.now()));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void issuedAtEqualToRevocation_isRejected() {
        Instant revokedAt = Instant.parse("2026-07-17T00:00:00Z");
        UserAccessTokenValidator validator = validatorFor(UserStatus.ACTIVE, revokedAt);
        UUID userId = UUID.randomUUID();
        given(userRepository.findAccessState(userId)).willReturn(Optional.of(accessState));

        var result = validator.validate(jwt(userId.toString(), revokedAt));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void issuedAtBeforeRevocation_isRejected() {
        Instant revokedAt = Instant.parse("2026-07-17T00:00:00Z");
        UserAccessTokenValidator validator = validatorFor(UserStatus.ACTIVE, revokedAt);
        UUID userId = UUID.randomUUID();
        given(userRepository.findAccessState(userId)).willReturn(Optional.of(accessState));

        var result = validator.validate(jwt(userId.toString(), revokedAt.minusSeconds(1)));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void activeUserIssuedAfterRevocation_isAccepted() {
        Instant revokedAt = Instant.parse("2026-07-17T00:00:00Z");
        UserAccessTokenValidator validator = validatorFor(UserStatus.ACTIVE, revokedAt);
        UUID userId = UUID.randomUUID();
        given(userRepository.findAccessState(userId)).willReturn(Optional.of(accessState));

        var result = validator.validate(jwt(userId.toString(), revokedAt.plusSeconds(1)));

        assertThat(result.hasErrors()).isFalse();
    }

    @Test
    void activeUserWithoutRevocation_isAccepted() {
        UserAccessTokenValidator validator = validatorFor(UserStatus.ACTIVE, null);
        UUID userId = UUID.randomUUID();
        given(userRepository.findAccessState(userId)).willReturn(Optional.of(accessState));

        var result = validator.validate(jwt(userId.toString(), Instant.now()));

        assertThat(result.hasErrors()).isFalse();
    }

    private UserAccessTokenValidator validatorFor(UserStatus status, Instant revokedAt) {
        given(accessState.getStatus()).willReturn(status);
        lenient().when(accessState.getAccessRevokedAt()).thenReturn(revokedAt);
        return new UserAccessTokenValidator(userRepository);
    }

    private Jwt jwt(String subject, Instant issuedAt) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject(subject)
                .expiresAt(Instant.parse("2026-07-18T00:00:00Z"));
        if (issuedAt != null) {
            builder.issuedAt(issuedAt);
        }
        return builder.build();
    }
}
