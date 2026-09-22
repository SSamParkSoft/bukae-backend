package com.java.bukae.user.entity.account;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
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
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_users_provider", // 소셜 계정 중복 방지
                columnNames = { "provider", "providerId" })
}, indexes = {
        @Index(name = "idx_users_email", columnList = "email") // 로그인 성능 최적화
})
public class User extends BaseTimeEntity {

    /**
     * PK 전략: UUID v4
     * <p>
     * <b>[PostgreSQL Optimization]</b><br>
     * PostgreSQL은 <b>uuid</b> 타입을 기본적으로 지원합니다.
     * 문자열(VARCHAR) 대신 Native UUID 타입을 사용하여 저장 효율성과 인덱싱 성능을 최적화합니다.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String profileImageUrl;

    // --- OAuth2 (Social Login) ---

    @Column(nullable = false, length = 20)
    private String provider; // google, kakao, naver

    @Column(nullable = false, length = 100)
    private String providerId; // sub (unique id)

    // --- Status & Security ---

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    @ElementCollection(fetch = FetchType.LAZY)
    @Enumerated(EnumType.STRING)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id", foreignKey = @ForeignKey(name = "fk_user_roles_user_id")))
    @Column(name = "role", length = 20)
    @BatchSize(size = 100)
    @Builder.Default
    private Set<Role> roles = new HashSet<>();

    // --- Meta Data ---

    @Embedded
    @Builder.Default
    private Membership membership = Membership.createDefault();

    @Column(nullable = false)
    @Builder.Default
    private boolean agreeMarketing = false;

    @Column
    private LocalDateTime lastLoginAt;

    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    @Column(name = "anonymized_at")
    private Instant anonymizedAt;

    @Column(name = "access_revoked_at")
    private Instant accessRevokedAt;

    @Column(name = "beta_trial_eligible", nullable = false)
    @Builder.Default
    private boolean betaTrialEligible = true;

    // ================= [Business Logic] =================

    public void addRole(Role role) {
        this.roles.add(role);
    }

    public boolean hasAdminAccess() {
        return status == UserStatus.ACTIVE && roles != null && roles.contains(Role.ADMIN);
    }

    public void clearRolesForWithdrawal() {
        this.roles.clear();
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

    public void markBetaTrialIneligible() {
        this.betaTrialEligible = false;
    }

    public void withdraw(Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("withdrawal timestamp is required");
        }
        this.status = UserStatus.WITHDRAWN;
        markBetaTrialIneligible();
        this.withdrawnAt = now;
        this.anonymizedAt = now;
        this.accessRevokedAt = now;
        this.email = "withdrawn+" + id + "@deleted.bukae.invalid";
        this.name = "탈퇴한 사용자";
        this.profileImageUrl = null;
        this.provider = "withdrawn";
        this.providerId = id.toString();
    }
}
