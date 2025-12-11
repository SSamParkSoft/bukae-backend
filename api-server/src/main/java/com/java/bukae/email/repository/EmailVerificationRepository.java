package com.java.bukae.email.repository;

import com.java.bukae.email.entity.EmailVerification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {
    
    // 이메일로 인증 정보 조회
    Optional<EmailVerification> findByEmail(String email);

    // 만료된 인증 정보 일괄 삭제 (스케줄러용)
    void deleteByExpiresAtBefore(LocalDateTime now);
}