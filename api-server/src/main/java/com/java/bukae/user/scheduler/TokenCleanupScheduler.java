package com.java.bukae.user.scheduler;

import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * [토큰 정리 스케줄러]
 * 만료된 리프레시 토큰을 정기적으로 삭제하여 DB 성능을 최적화합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TokenCleanupScheduler {

    private final RefreshTokenRepository refreshTokenRepository;

    /**
     * [매일 새벽 3시에 실행]
     * 만료된 토큰은 더 이상 사용할 수 없으므로 DB 에서 제거합니다.
     * 벌크 삭제 연산이므로 트랜잭션 처리가 필수입니다.
     */
    @Transactional
    @Scheduled(cron = "0 0 3 * * *") // 초 분 시 일 월 요일
    public void cleanupExpiredTokens() {
        log.info("🧹 [Cleanup] 만료된 리프레시 토큰 정리 작업을 시작합니다.");

        try {
            LocalDateTime now = LocalDateTime.now();

            // 리포지토리에서 만든 @Modifying 쿼리 호출
            refreshTokenRepository.deleteAllByExpiryDateBefore(now);

            log.info("✅ [Cleanup] 만료된 리프레시 토큰 정리가 완료되었습니다.");
        } catch (Exception e) {
            log.error("❌ [Cleanup] 토큰 정리 중 오류 발생: {}", e.getMessage());
        }
    }
}