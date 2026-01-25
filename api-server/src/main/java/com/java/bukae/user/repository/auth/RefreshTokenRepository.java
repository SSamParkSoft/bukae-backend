package com.java.bukae.user.repository.auth;

import com.java.bukae.user.entity.auth.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * [리프레시 토큰 리포지토리]
 */
@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /**
     * 토큰 값으로 조회 (재발급 시 사용)
     */
    Optional<RefreshToken> findByTokenValue(String tokenValue);

    /**
     * 사용자 ID로 조회 (중복 로그인 방지 또는 기존 세션 갱신 시 사용)
     */
    Optional<RefreshToken> findByUserId(UUID userId);

    /**
     * 특정 사용자의 모든 토큰 삭제 (로그아웃 또는 강제 탈퇴 시 사용)
     */
    void deleteByUserId(UUID userId);

    /**
     * [벌크 삭제] 만료된 토큰을 한 번에 정리 (스케줄러에서 사용)
     * &#064;Modifying(clearAutomatically = true)는 벌크 연산 후 영속성 컨텍스트를 비워 정합성을 유지합니다.
     */
    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM RefreshToken rt WHERE rt.expiryDate < :now")
    void deleteAllByExpiryDateBefore(LocalDateTime now);
}