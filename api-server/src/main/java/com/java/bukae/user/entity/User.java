package com.java.bukae.user.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * <h2>[사용자 엔티티]</h2>
 * <p>
 * 서비스의 핵심 회원 정보를 담고 있습니다.<br>
 * 환경에 맞춰 <b>UUID(v4)</b>를 PK로 사용하며,
 * 대용량 처리를 대비해 <b>인덱스 및 스토리지 최적화</b>가 적용되어 있습니다.
 * </p>
 */
@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EntityListeners(AuditingEntityListener.class)
@Table(
        name = "users",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_users_provider", // 소셜 계정 중복 방지
                        columnNames = {"provider", "providerId"}
                )
        },
        indexes = {
                @Index(name = "idx_users_email", columnList = "email") // 로그인 성능 최적화
        }
)
public class User {

    /**
     * PK 전략: UUID v4
     * <p>
     * <b>[Optimization]</b><br>
     * 문자열(VARCHAR 36) 대신 <b>BINARY(16)</b>로 저장하여 스토리지 40% 절약 및 인덱스 스캔 속도를 향상시킵니다.
     * MySQL 기준 가장 효율적인 UUID 저장 방식입니다.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String profileImageUrl;

    // --- OAuth2 (Social Login) ---

    @Column(nullable = false, length = 20)
    private String provider;   // google, kakao, naver

    @Column(nullable = false, length = 100)
    private String providerId; // sub (unique id)

    // --- Status & Security ---

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    /*
     * [Optimization]
     * 1. FetchType.LAZY: 불필요한 조인을 막아 조회 성능 확보
     * 2. @BatchSize(100): 'IN' 쿼리를 사용하여 N+1 문제 해결 (User 목록 조회 시 성능 향상)
     */
    @ElementCollection(fetch = FetchType.LAZY)
    @Enumerated(EnumType.STRING)
    @CollectionTable(
            name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id", foreignKey = @ForeignKey(name = "fk_user_roles_user_id"))
    )
    @Column(name = "role", length = 20)
    @BatchSize(size = 100)
    @Builder.Default
    private Set<Role> roles = new HashSet<>();

    // --- Meta Data ---

    @Column(nullable = false)
    @Builder.Default
    private boolean agreeMarketing = false;

    @Column
    private LocalDateTime lastLoginAt;

    @CreatedDate
    @Column(updatable = false, nullable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    // ================= [Business Logic] =================

    public void addRole(Role role) {
        this.roles.add(role);
    }

    public void updateProfile(String name, String profileImageUrl) {
        if (name != null && !name.isBlank()) {
            this.name = name;
        }
        if (profileImageUrl != null && !profileImageUrl.isBlank()) {
            this.profileImageUrl = profileImageUrl;
        }
    }

    public void updateLastLogin() {
        this.lastLoginAt = LocalDateTime.now();
    }

    public void banUser() {
        this.status = UserStatus.BANNED;
    }
}