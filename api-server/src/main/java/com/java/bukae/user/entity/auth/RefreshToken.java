package com.java.bukae.user.entity.auth;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Server-side refresh session state.
 */
@Entity
@Table(name = "refresh_tokens", indexes = {
        @Index(name = "ux_refresh_tokens_token_hash", columnList = "token_hash", unique = true),
        @Index(name = "idx_refresh_tokens_user_id", columnList = "user_id"),
        @Index(name = "idx_refresh_tokens_family_id", columnList = "family_id"),
        @Index(name = "idx_refresh_tokens_expires_at", columnList = "expires_at")
})
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    private String tokenHash;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "family_id", nullable = false, columnDefinition = "uuid")
    private UUID familyId;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "rotated_at")
    private LocalDateTime rotatedAt;

    @Column(name = "replaced_by_token_id")
    private Long replacedByTokenId;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    @Column(name = "user_agent_hash", length = 128)
    private String userAgentHash;

    @Column(name = "ip_hash", length = 128)
    private String ipHash;

    public static RefreshToken issue(
            UUID userId,
            String tokenHash,
            UUID familyId,
            LocalDateTime expiresAt,
            String userAgentHash,
            String ipHash) {
        return RefreshToken.builder()
                .userId(userId)
                .tokenHash(tokenHash)
                .familyId(familyId)
                .expiresAt(expiresAt)
                .lastUsedAt(LocalDateTime.now())
                .userAgentHash(userAgentHash)
                .ipHash(ipHash)
                .build();
    }

    public boolean isExpired() {
        return expiresAt.isBefore(LocalDateTime.now());
    }

    public boolean isActive() {
        return revokedAt == null && rotatedAt == null && !isExpired();
    }

    public boolean wasConsumed() {
        return revokedAt != null || rotatedAt != null;
    }

    public void markUsed() {
        this.lastUsedAt = LocalDateTime.now();
    }

    public void markRotated(Long replacementTokenId) {
        this.rotatedAt = LocalDateTime.now();
        this.replacedByTokenId = replacementTokenId;
    }

    public void revoke() {
        if (this.revokedAt == null) {
            this.revokedAt = LocalDateTime.now();
        }
    }
}
