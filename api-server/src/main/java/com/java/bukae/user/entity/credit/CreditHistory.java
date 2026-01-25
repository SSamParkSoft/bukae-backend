package com.java.bukae.user.entity.credit;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * <h2>[크레딧 거래 원장 (Ledger)]</h2>
 * <p>
 * 모든 자금 흐름을 기록하는 불변(Immutable) 로그 테이블입니다.<br>
 * <b>절대 수정(Update)하거나 삭제(Delete)해서는 안 됩니다.</b>
 * </p>
 */
@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "credit_history", indexes = {
        @Index(name = "idx_credit_history_user_id_created_at", columnList = "userId, createdAt DESC")
})
@EntityListeners(AuditingEntityListener.class)
public class CreditHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @NonNull
    private CreditType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    @NonNull
    private CreditStatus status = CreditStatus.SUCCESS;

    /**
     * 변동량 (양수: 증가, 음수: 감소)
     * 예: +500, -100
     */
    @Column(nullable = false)
    @NonNull
    private Long amount;

    /**
     * 거래 직후의 잔액 스냅샷
     * - 데이터 무결성 검증용 (Reconciliation)
     */
    @Column(nullable = false)
    @NonNull
    private Long balanceSnapshot;

    @Column(length = 255)
    private String description;

    /**
     * 관련 외부 ID (결제 ID, Studio Job ID 등)
     * 추적성을 위해 기록
     */
    @Column(columnDefinition = "uuid")
    private UUID referenceId;

    @CreatedDate
    @Column(updatable = false)
    private LocalDateTime createdAt;
}
