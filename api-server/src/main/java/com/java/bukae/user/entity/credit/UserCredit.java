package com.java.bukae.user.entity.credit;

import com.java.bukae.common.BaseTimeEntity;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

/**
 * <h2>[유저 크레딧 지갑]</h2>
 * <p>
 * 사용자의 현재 보유 크레딧(잔액)을 관리하는 스냅샷 엔티티입니다.<br>
 * 동시성 제어를 위해 비즈니스 로직에서 반드시 <b>Pessimistic Lock</b>을 획득해야 합니다.
 * </p>
 */
@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "user_credits")
public class UserCredit extends BaseTimeEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @NonNull
    private UUID userId;

    @Column(nullable = false)
    @Builder.Default
    @NonNull
    private Long balance = 0L;

    /**
     * 마지막으로 반영된 히스토리 ID (Audit Trail 연결 고리)
     * - 어떤 거래로 인해 현재 잔액이 되었는지 빠르게 추적 가능
     */
    @Column
    private Long lastHistoryId;

    @Version
    private Long version; // 안전 장치 (낙관적 락)

    // ================= [Business Logic] =================

    /**
     * 크레딧 증가 (충전, 환불 등)
     */
    public void addBalance(Long amount, Long historyId) {
        if (amount < 0)
            throw new IllegalArgumentException("증가액은 음수일 수 없습니다.");
        this.balance += amount;
        this.lastHistoryId = historyId; // 업데이트 원인 기록
    }

    /**
     * 크레딧 차감 (사용)
     * 잔액 부족 시 예외 발생
     */
    public void removeBalance(Long amount, Long historyId) {
        if (amount < 0)
            throw new IllegalArgumentException("차감액은 음수일 수 없습니다.");

        if (this.balance < amount) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_CREDIT); // 별도 ErrorCode 정의 필요
        }
        this.balance -= amount;
        this.lastHistoryId = historyId;
    }
}
