package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.CreditAllocation;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditSettlementReason;
import com.java.bukae.user.entity.credit.CreditStatus;
import com.java.bukae.user.entity.credit.CreditType;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AccountWithdrawalCreditService {
    private static final String IDEMPOTENCY_PREFIX = "account-withdrawal:v1:";

    private final UserCreditRepository walletRepository;
    private final CreditBucketRepository bucketRepository;
    private final CreditEventRepository eventRepository;
    private final CreditAllocationRepository allocationRepository;
    private final CreditHistoryRepository historyRepository;

    @Transactional
    public void close(UUID userId, Instant withdrawnAt) {
        if (userId == null || withdrawnAt == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        walletRepository.insertIfAbsent(userId);
        UserCredit wallet = walletRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        List<CreditBucket> buckets = bucketRepository.findByUserIdForUpdate(userId);
        long availableTotal = buckets.stream().mapToLong(CreditBucket::getAvailableAmount).sum();
        if (availableTotal != wallet.getBalance()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "credit wallet and buckets are inconsistent");
        }

        String idempotencyKey = IDEMPOTENCY_PREFIX + userId;
        eventRepository.lockIdempotencyKey(idempotencyKey);
        Optional<CreditEvent> existing = eventRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            CreditEvent event = existing.get();
            if (event.getUserId().equals(userId)
                    && event.getEventType() == CreditEventType.ACCOUNT_WITHDRAWAL
                    && event.getStatus() == CreditEventStatus.SETTLED
                    && event.getBalanceSnapshot() == 0L
                    && wallet.getBalance() == 0L) {
                return;
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "account withdrawal ledger conflict");
        }

        Map<UUID, Long> closableAmounts = new HashMap<>();
        long closedTotal = 0L;
        for (CreditBucket bucket : buckets) {
            long closable = bucket.getAvailableAmount();
            closableAmounts.put(bucket.getBucketId(), closable);
            bucket.closeForWithdrawal();
            closedTotal += closable;
        }
        if (closedTotal == 0L) {
            if (wallet.getBalance() != 0L) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "non-zero wallet without spendable buckets");
            }
            return;
        }

        LocalDateTime at = LocalDateTime.ofInstant(withdrawnAt, ZoneOffset.UTC);
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(UUID.randomUUID())
                .userId(userId)
                .eventType(CreditEventType.ACCOUNT_WITHDRAWAL)
                .status(CreditEventStatus.SETTLED)
                .requestedAmount(closedTotal)
                .committedAmount(closedTotal)
                .releasedAmount(0L)
                .balanceSnapshot(0L)
                .idempotencyKey(idempotencyKey)
                .referenceId(userId)
                .description("회원탈퇴 잔액 종료")
                .settlementReason(CreditSettlementReason.SUCCESS)
                .settledAt(at)
                .build());
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId)
                .type(CreditType.ACCOUNT_WITHDRAWAL)
                .status(CreditStatus.SUCCESS)
                .amount(-closedTotal)
                .balanceSnapshot(0L)
                .description("회원탈퇴 잔액 종료")
                .referenceId(userId)
                .build());
        for (CreditBucket bucket : buckets) {
            long closed = closableAmounts.getOrDefault(bucket.getBucketId(), 0L);
            if (closed > 0L) {
                allocationRepository.save(CreditAllocation.builder()
                        .allocationId(UUID.randomUUID())
                        .userId(userId)
                        .creditEventId(event.getEventId())
                        .creditBucketId(bucket.getBucketId())
                        .allocatedAmount(closed)
                        .committedAmount(closed)
                        .releasedAmount(0L)
                        .build());
            }
        }
        wallet.removeBalance(closedTotal, history.getId());
        if (wallet.getBalance() != 0L) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "wallet did not close to zero");
        }
    }
}
