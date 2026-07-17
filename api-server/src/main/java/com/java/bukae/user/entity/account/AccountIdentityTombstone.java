package com.java.bukae.user.entity.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "account_identity_tombstones", uniqueConstraints = @UniqueConstraint(
        name = "uk_account_identity_tombstones_identity",
        columnNames = {"provider", "provider_subject_hash"}))
public class AccountIdentityTombstone {

    @Id
    @Column(name = "tombstone_id", nullable = false, columnDefinition = "uuid")
    private UUID tombstoneId;

    @Column(nullable = false, length = 20)
    private String provider;

    @Column(name = "provider_subject_hash", nullable = false, length = 64)
    private String providerSubjectHash;

    @Column(name = "withdrawn_user_id", nullable = false, columnDefinition = "uuid")
    private UUID withdrawnUserId;

    @Column(name = "beta_granted", nullable = false)
    private boolean betaGranted;

    @Column(name = "retention_until")
    private Instant retentionUntil;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public void reuseForWithdrawal(UUID currentUserId, boolean currentBetaGranted, Instant now) {
        this.withdrawnUserId = Objects.requireNonNull(currentUserId, "currentUserId");
        this.betaGranted = this.betaGranted || currentBetaGranted;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }
}
