package com.java.bukae.user.entity.credit;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity @Getter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "credit_events",
        uniqueConstraints = @UniqueConstraint(name = "uk_credit_events_idempotency_key", columnNames = "idempotency_key"),
        indexes = {
                @Index(name = "idx_credit_events_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_credit_events_reference", columnList = "reference_id, event_type"),
                @Index(name = "idx_credit_events_stale", columnList = "status, stale_after_at")
        })
@Check(constraints = "requested_amount > 0 and committed_amount >= 0 and released_amount >= 0 and committed_amount + released_amount <= requested_amount")
public class CreditEvent extends BaseTimeEntity {
    @Id @Column(name = "event_id", nullable = false, columnDefinition = "uuid") @NonNull private UUID eventId;
    @Column(name = "user_id", nullable = false, columnDefinition = "uuid") @NonNull private UUID userId;
    @Enumerated(EnumType.STRING) @Column(name = "event_type", nullable = false, length = 30) @NonNull private CreditEventType eventType;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 30) @NonNull private CreditEventStatus status;
    @Column(name = "requested_amount", nullable = false) @NonNull private Long requestedAmount;
    @Column(name = "committed_amount", nullable = false) @Builder.Default @NonNull private Long committedAmount = 0L;
    @Column(name = "released_amount", nullable = false) @Builder.Default @NonNull private Long releasedAmount = 0L;
    @Column(name = "balance_snapshot", nullable = false) @NonNull private Long balanceSnapshot;
    @Column(name = "idempotency_key", nullable = false, length = 180) @NonNull private String idempotencyKey;
    @Column(name = "reference_id", columnDefinition = "uuid") private UUID referenceId;
    @Column(name = "description", nullable = false, length = 255) @NonNull private String description;
    @Enumerated(EnumType.STRING) @Column(name = "settlement_reason", length = 30) private CreditSettlementReason settlementReason;
    @Column(name = "stale_after_at") private LocalDateTime staleAfterAt;
    @Column(name = "settled_at") private LocalDateTime settledAt;
    @Column(name = "reference_recovery_state", length = 32) private String referenceRecoveryState;
    @Column(name = "reference_recovery_claim_token", columnDefinition = "uuid") private UUID referenceRecoveryClaimToken;
    @Column(name = "reference_recovery_claimed_at") private LocalDateTime referenceRecoveryClaimedAt;
    @Column(name = "reference_recovery_attempt_count", nullable = false)
    @Builder.Default private Integer referenceRecoveryAttemptCount = 0;
    @Column(name = "reference_recovery_terminal_at") private LocalDateTime referenceRecoveryTerminalAt;
    @Version @Column(name = "version", nullable = false) @Builder.Default private Long version = 0L;

    public boolean isSettled() { return status == CreditEventStatus.SETTLED; }
    public void settle(long committed, long released, CreditSettlementReason reason, LocalDateTime at) {
        if (isSettled()) return;
        if (committed < 0 || released < 0 || committed + released != requestedAmount) throw new IllegalArgumentException("전체 예약 금액을 정산해야 합니다.");
        committedAmount = committed; releasedAmount = released; settlementReason = reason; settledAt = at; status = CreditEventStatus.SETTLED;
    }

    public boolean claimReferenceRecovery(UUID token, LocalDateTime at) {
        if (token == null || status != CreditEventStatus.RESERVED
                || (referenceRecoveryState != null && !"PENDING".equals(referenceRecoveryState))
                || referenceRecoveryClaimToken != null
                || referenceRecoveryAttemptCount != 0) return false;
        referenceRecoveryClaimToken = token;
        referenceRecoveryClaimedAt = at;
        referenceRecoveryAttemptCount = 1;
        referenceRecoveryState = "CLAIMED";
        return true;
    }

    public void completeReferenceRecovery(UUID token, String terminalState, LocalDateTime at) {
        if (token == null || !token.equals(referenceRecoveryClaimToken)
                || !"CLAIMED".equals(referenceRecoveryState)
                || referenceRecoveryAttemptCount != 1
                || (!"COMPLETED".equals(terminalState) && !"HARD_STOP".equals(terminalState))) {
            throw new IllegalStateException("reference recovery claim is not valid");
        }
        referenceRecoveryState = terminalState;
        referenceRecoveryTerminalAt = at;
        referenceRecoveryClaimToken = null;
        referenceRecoveryClaimedAt = null;
    }
}
