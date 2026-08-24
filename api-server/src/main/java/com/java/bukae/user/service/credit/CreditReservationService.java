package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.repository.credit.*;
import com.java.bukae.user.service.subscription.SubscriptionPeriodUsageFence;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class CreditReservationService {
    private final BetaCreditGrantService betaCreditGrantService;
    private final UserCreditRepository userCreditRepository;
    private final CreditBucketRepository bucketRepository;
    private final CreditEventRepository eventRepository;
    private final CreditAllocationRepository allocationRepository;
    private final CreditHistoryRepository historyRepository;
    private final SubscriptionPeriodUsageFence usageFence;
    private final AccountLifecycleFence lifecycleFence;
    private final SpendableCreditPoolService spendableCreditPoolService;

    @Autowired
    public CreditReservationService(BetaCreditGrantService betaCreditGrantService, UserCreditRepository userCreditRepository,
                                    CreditBucketRepository bucketRepository, CreditEventRepository eventRepository,
                                    CreditAllocationRepository allocationRepository, CreditHistoryRepository historyRepository,
                                    SubscriptionPeriodUsageFence usageFence, AccountLifecycleFence lifecycleFence) {
        this(betaCreditGrantService, userCreditRepository, bucketRepository, eventRepository, allocationRepository,
                historyRepository, usageFence, lifecycleFence, null);
    }

    @Transactional
    public CreditEvent reserve(UUID userId, long amount, String idempotencyKey, UUID referenceId, String description) {
        if (userId == null || amount <= 0 || idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        lifecycleFence.lockActive(userId);
        UserCredit wallet = betaCreditGrantService.ensureGranted(userId);
        eventRepository.lockIdempotencyKey(idempotencyKey);
        Optional<CreditEvent> duplicate = eventRepository.findByIdempotencyKey(idempotencyKey);
        if (duplicate.isPresent()) {
            CreditEvent existing = duplicate.get();
            if (!Objects.equals(existing.getUserId(), userId)
                    || !Objects.equals(existing.getRequestedAmount(), amount)
                    || !Objects.equals(existing.getReferenceId(), referenceId)
                    || !Objects.equals(existing.getDescription(), description)) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            return existing;
        }

        LocalDateTime now = LocalDateTime.now();
        List<CreditBucket> buckets = spendableCreditPoolService == null
                ? bucketRepository.findAvailableForUpdate(userId, now)
                : spendableCreditPoolService.lock(userId, now);
        long remaining = amount;
        UUID eventId = UUID.randomUUID();
        List<CreditAllocation> allocations = new ArrayList<>();
        for (CreditBucket bucket : buckets) {
            if (remaining == 0) break;
            long allocated = Math.min(remaining, bucket.getAvailableAmount());
            if (allocated == 0) continue;
            bucket.reserve(allocated);
            allocations.add(CreditAllocation.builder()
                    .allocationId(UUID.randomUUID()).userId(userId).creditEventId(eventId)
                    .creditBucketId(bucket.getBucketId()).allocatedAmount(allocated).build());
            remaining -= allocated;
        }
        if (remaining != 0) throw new BusinessException(ErrorCode.INSUFFICIENT_CREDIT);

        long balanceSnapshot = wallet.getBalance() - amount;
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(eventId).userId(userId).eventType(CreditEventType.RESERVATION)
                .status(CreditEventStatus.RESERVED).requestedAmount(amount)
                .balanceSnapshot(balanceSnapshot).idempotencyKey(idempotencyKey)
                .referenceId(referenceId).description(description).staleAfterAt(now.plusHours(24)).build());
        allocationRepository.saveAll(allocations);
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.USE).status(CreditStatus.SUCCESS).amount(-amount)
                .balanceSnapshot(balanceSnapshot).description(description).referenceId(referenceId).build());
        wallet.removeBalance(amount, history.getId());
        return event;
    }

    @Transactional
    public CreditEvent settleByReference(UUID referenceId, long committedAmount, CreditSettlementReason reason) {
        UUID eventId = eventRepository.findEventIdByReference(referenceId, CreditEventType.RESERVATION)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return settle(eventId, committedAmount, reason);
    }

    @Transactional
    public Optional<CreditEvent> releaseSystemFailureIfPresent(UUID referenceId) {
        if (referenceId == null) {
            return Optional.empty();
        }
        Optional<UUID> eventId = eventRepository.findEventIdByReference(referenceId, CreditEventType.RESERVATION);
        return eventId.map(id -> settle(id, 0L, CreditSettlementReason.SYSTEM_FAILURE));
    }

    @Transactional
    public CreditEvent commitByReference(UUID referenceId) {
        UUID eventId = eventRepository.findEventIdByReference(referenceId, CreditEventType.RESERVATION)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        long requested = eventRepository.findRequestedAmountByEventId(eventId).orElseThrow();
        return settle(eventId, requested, CreditSettlementReason.SUCCESS);
    }

    @Transactional
    public CreditEvent settleReleaseAmountByReference(UUID referenceId, long releasedAmount) {
        UUID eventId = eventRepository.findEventIdByReference(referenceId, CreditEventType.RESERVATION)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        long requested = eventRepository.findRequestedAmountByEventId(eventId).orElseThrow();
        return settle(eventId, requested - releasedAmount, CreditSettlementReason.SUCCESS);
    }

    @Transactional
    public CreditEvent settle(UUID eventId, long committedAmount, CreditSettlementReason reason) {
        SubscriptionPeriodUsageFence.LockedUsage usage = usageFence.lock(eventId);
        UUID userId = eventRepository.findUserIdByEventId(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditEvent event = eventRepository.findByIdForUpdate(eventId).orElseThrow();
        usageFence.revalidate(event, usage);
        if (event.isSettled()) {
            usageFence.markUsed(usage, event);
            return event;
        }
        if (committedAmount < 0 || committedAmount > event.getRequestedAmount()) {
            throw new BusinessException(ErrorCode.INVALID_CREDIT_AMOUNT);
        }
        List<CreditAllocation> allocations = allocationRepository.findByCreditEventIdForUpdate(eventId);
        Map<UUID, CreditBucket> buckets = new HashMap<>();
        bucketRepository.findAllByIdForUpdate(allocations.stream().map(CreditAllocation::getCreditBucketId).toList())
                .forEach(bucket -> buckets.put(bucket.getBucketId(), bucket));
        LocalDateTime now = LocalDateTime.now();
        if (!validRecordedAllocations(event, allocations, buckets, userId)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        long effectiveCommittedAmount = committedAmount;
        CreditSettlementReason effectiveReason = reason;
        long commitRemaining = effectiveCommittedAmount;
        long releasedTotal = 0;
        for (CreditAllocation allocation : allocations) {
            long committed = Math.min(commitRemaining, allocation.getAllocatedAmount());
            long released = allocation.getAllocatedAmount() - committed;
            CreditBucket bucket = Objects.requireNonNull(buckets.get(allocation.getCreditBucketId()));
            bucket.commit(committed);
            bucket.release(released, now, effectiveReason == CreditSettlementReason.SYSTEM_FAILURE);
            allocation.settle(committed, released);
            commitRemaining -= committed;
            releasedTotal += released;
        }
        if (commitRemaining != 0) throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR);
        if (releasedTotal > 0) {
            long balanceSnapshot = wallet.getBalance() + releasedTotal;
            CreditHistory history = historyRepository.save(CreditHistory.builder()
                    .userId(event.getUserId()).type(CreditType.REFUND).status(CreditStatus.SUCCESS)
                    .amount(releasedTotal).balanceSnapshot(balanceSnapshot)
                    .description("예약 정산 반환: " + event.getDescription()).referenceId(event.getReferenceId()).build());
            wallet.addBalance(releasedTotal, history.getId());
        }
        event.settle(effectiveCommittedAmount, releasedTotal, effectiveReason, now);
        usageFence.markUsed(usage, event);
        return event;
    }

    /** Validates only recorded reservation ownership; availableAmount may legitimately be zero. */
    private boolean validRecordedAllocations(CreditEvent event, List<CreditAllocation> allocations,
                                             Map<UUID, CreditBucket> buckets, UUID userId) {
        if (allocations.isEmpty()) return false;
        long total = 0L;
        for (CreditAllocation allocation : allocations) {
            CreditBucket bucket = buckets.get(allocation.getCreditBucketId());
            if (bucket == null || !Objects.equals(allocation.getUserId(), userId)
                    || !Objects.equals(bucket.getUserId(), userId)
                    || allocation.getAllocatedAmount() <= 0
                    || bucket.getReservedAmount() < allocation.getAllocatedAmount()) return false;
            total += allocation.getAllocatedAmount();
        }
        return total == event.getRequestedAmount();
    }
}
