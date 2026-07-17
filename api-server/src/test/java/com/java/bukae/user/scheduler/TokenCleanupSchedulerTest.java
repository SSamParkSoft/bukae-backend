package com.java.bukae.user.scheduler;

import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TokenCleanupSchedulerTest {

    @Mock RefreshTokenRepository refreshTokenRepository;

    @Test
    void cleanupExpiredTokens_deletesOnlyByExpiresAtBeforeNow() {
        new TokenCleanupScheduler(refreshTokenRepository).cleanupExpiredTokens();

        verify(refreshTokenRepository).deleteAllByExpiresAtBefore(any(LocalDateTime.class));
    }
}
