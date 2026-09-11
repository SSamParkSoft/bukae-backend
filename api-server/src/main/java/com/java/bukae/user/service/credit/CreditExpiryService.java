package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.repository.credit.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CreditExpiryService {
    private final UserCreditRepository userCreditRepository;
    private final CreditBucketRepository bucketRepository;
    private final CreditEventRepository eventRepository;
    private final CreditAllocationRepository allocationRepository;
    private final CreditHistoryRepository historyRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<CreditEvent> expireAvailable(UUID bucketId, LocalDateTime now) {
        if (!bucketRepository.tryLockExpiryBucket(bucketId)) return Optional.empty();
        UUID userId = bucketRepository.findUserIdByBucketId(bucketId).orElse(null);
        if (userId == null) return Optional.empty();
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditBucket bucket = bucketRepository.findByIdForUpdateSkipLocked(bucketId).orElse(null);
        if (bucket == null || (bucket.getBucketType() != CreditBucketType.PRO_PLAN
                && bucket.getBucketType() != CreditBucketType.TOP_UP)
                || bucket.getExpiresAt() == null || bucket.getExpiresAt().isAfter(now)
                || bucket.getAvailableAmount() == 0L) {
            return Optional.empty();
        }

        // The bucket version changes when a post-expiry reservation is released.
        // Including it allows that newly available balance to expire even though
        // an earlier expiry event for the same bucket/date already exists.
        String idempotencyKey = "expiry:v2:" + bucketId + ":" + bucket.getExpiresAt() + ":" + bucket.getVersion();
        eventRepository.lockIdempotencyKey(idempotencyKey);
        Optional<CreditEvent> duplicate = eventRepository.findByIdempotencyKey(idempotencyKey);
        if (duplicate.isPresent()) return duplicate;

        long amount = bucket.expireAvailable();
        long balanceSnapshot = wallet.getBalance() - amount;
        String description = bucket.getBucketType() == CreditBucketType.TOP_UP
                ? "충전 크레딧 유효기간 만료" : "Pro 크레딧 유효기간 만료";
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.USE).status(CreditStatus.SUCCESS).amount(-amount)
                .balanceSnapshot(balanceSnapshot).description(description)
                .referenceId(bucketId).build());
        wallet.removeBalance(amount, history.getId());
        UUID eventId = UUID.randomUUID();
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(eventId).userId(userId).eventType(CreditEventType.EXPIRY)
                .status(CreditEventStatus.SETTLED).requestedAmount(amount).committedAmount(amount)
                .releasedAmount(0L).balanceSnapshot(balanceSnapshot).idempotencyKey(idempotencyKey)
                .referenceId(bucketId).description(description)
                .settlementReason(CreditSettlementReason.SUCCESS).settledAt(now).build());
        allocationRepository.save(CreditAllocation.builder()
                .allocationId(UUID.randomUUID()).userId(userId).creditEventId(eventId)
                .creditBucketId(bucketId).allocatedAmount(amount).committedAmount(amount).releasedAmount(0L).build());
        return Optional.of(event);
    }
}
