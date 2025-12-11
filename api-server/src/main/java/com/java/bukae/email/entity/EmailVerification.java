package com.java.bukae.email.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 이메일 인증 정보를 저장하는 JPA 엔티티입니다.
 * 인증 코드 발송 내역과 인증 성공 여부(verified)를 관리합니다.
 */
@Entity
@Table(name = "email_verifications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(nullable = false, unique = true) // 이메일당 하나의 인증 정보만 유지
    private String email;

    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private boolean verified; // 인증 성공 여부 플래그

    @Builder
    public EmailVerification(String email, String code, LocalDateTime expiresAt) {
        this.email = email;
        this.code = code;
        this.expiresAt = expiresAt;
        this.verified = false; // 기본값은 미인증 상태
    }

    /**
     * 인증 코드를 갱신합니다. (재전송 시 사용)
     * 코드가 바뀌면 인증 상태도 다시 false로 초기화됩니다.
     */
    public void updateCode(String newCode, LocalDateTime newExpiresAt) {
        this.code = newCode;
        this.expiresAt = newExpiresAt;
        this.verified = false;
    }

    /**
     * 인증 성공 처리
     * 상태를 verified = true로 변경합니다.
     */
    public void confirmVerification() {
        this.verified = true;
    }
}