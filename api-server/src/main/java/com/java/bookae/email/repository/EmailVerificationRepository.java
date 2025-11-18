package com.java.bookae.email.repository;

import com.java.bookae.email.entity.EmailVerification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link EmailVerification} 엔티티에 대한 데이터베이스 접근을 처리하는 리포지토리입니다.
 */
@Repository
public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

    /**
     * 주어진 이메일에 대한 가장 최신의 인증 정보를 조회합니다.
     * @param email 조회할 이메일
     * @return 가장 최신의 {@link EmailVerification} 엔티티를 포함하는 {@link Optional}
     */
    Optional<EmailVerification> findFirstByEmailOrderByExpiresAtDesc(String email);

    /**
     * 지정된 시간 이전에 만료된 모든 인증 정보를 삭제합니다.
     * @param now 현재 시간
     */
    void deleteByExpiresAtBefore(LocalDateTime now);
}
