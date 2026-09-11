package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.repository.credit.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CreditGrantService {
    private static final String PLAN_GRANT_PREFIX = "plan:v1:";
    private static final String TOP_UP_GRANT_PREFIX = "topup:v1:";
    private static final String TOP_UP_REFUND_PREFIX = "topup-refund:v1:";
    private static final String SUBSCRIPTION_REFUND_PREFIX = "subscription-refund:v1:";

    private final BetaCreditGrantService betaCreditGrantService;
    private final CreditBucketRepository bucketRepository;
    private final CreditEventRepository eventRepository;
    private final CreditAllocationRepository allocationRepository;
    private final CreditHistoryRepository historyRepository;
    private final UserCreditRepository userCreditRepository;

    @Transactional
    public CreditEvent grantPlan(
            UUID userId,
            UUID subscriptionId,
            int periodIndex,
            UUID periodId,
            long amount,
            LocalDateTime expiresAt,
            LocalDateTime grantedAt
    ) {
        if (userId == null || subscriptionId == null || periodId == null || periodIndex <= 0
                || amount <= 0 || grantedAt == null || expiresAt == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        UserCredit wallet = betaCreditGrantService.ensureGranted(userId);
        String grantKey = PLAN_GRANT_PREFIX + subscriptionId + ":" + periodIndex;
        eventRepository.lockIdempotencyKey(grantKey);
        Optional<CreditEvent> duplicate = eventRepository.findByIdempotencyKey(grantKey);
        if (duplicate.isPresent()) {
            CreditEvent existing = duplicate.get();
            if (!Objects.equals(existing.getUserId(), userId)
                    || !Objects.equals(existing.getReferenceId(), periodId)
                    || !Objects.equals(existing.getRequestedAmount(), amount)
                    || existing.getEventType() != CreditEventType.GRANT) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            CreditBucket existingBucket = bucketRepository.findByGrantKey(grantKey).orElse(null);
            if (existingBucket == null || !Objects.equals(existingBucket.getUserId(), userId)
                    || existingBucket.getBucketType() != CreditBucketType.PRO_PLAN
                    || !Objects.equals(existingBucket.getGrantedAmount(), amount)
                    || !Objects.equals(existingBucket.getExpiresAt(), expiresAt)) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            return existing;
        }

        UUID bucketId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        long balanceSnapshot = wallet.getBalance() + amount;
        String description = "Pro 구독 " + periodIndex + "회차 크레딧 지급";
        bucketRepository.save(CreditBucket.builder()
                .bucketId(bucketId).userId(userId).bucketType(CreditBucketType.PRO_PLAN)
                .grantKey(grantKey).grantedAmount(amount).availableAmount(amount).reservedAmount(0L)
                .grantedAt(grantedAt).expiresAt(expiresAt).build());
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(eventId).userId(userId).eventType(CreditEventType.GRANT)
                .status(CreditEventStatus.SETTLED).requestedAmount(amount).committedAmount(amount)
                .releasedAmount(0L).balanceSnapshot(balanceSnapshot).idempotencyKey(grantKey)
                .referenceId(periodId).description(description)
                .settlementReason(CreditSettlementReason.SUCCESS).settledAt(grantedAt).build());
        allocationRepository.save(CreditAllocation.builder()
                .allocationId(UUID.randomUUID()).userId(userId).creditEventId(eventId)
                .creditBucketId(bucketId).allocatedAmount(amount).committedAmount(amount).releasedAmount(0L).build());
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.EVENT).status(CreditStatus.SUCCESS).amount(amount)
                .balanceSnapshot(balanceSnapshot).description(description).referenceId(periodId).build());
        wallet.addBalance(amount, history.getId());
        return event;
    }

    @Transactional
    public CreditEvent grantTopUp(UUID userId, UUID purchaseId, long amount, LocalDateTime grantedAt) {
        if (userId == null || purchaseId == null || amount <= 0 || grantedAt == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        UserCredit wallet = betaCreditGrantService.ensureGranted(userId);
        String grantKey = TOP_UP_GRANT_PREFIX + purchaseId;
        eventRepository.lockIdempotencyKey(grantKey);
        Optional<CreditEvent> duplicate = eventRepository.findByIdempotencyKey(grantKey);
        if (duplicate.isPresent()) {
            CreditEvent existing = duplicate.get();
            if (!Objects.equals(existing.getUserId(), userId)
                    || !Objects.equals(existing.getReferenceId(), purchaseId)
                    || !Objects.equals(existing.getRequestedAmount(), amount)
                    || existing.getEventType() != CreditEventType.GRANT) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            CreditBucket existingBucket = bucketRepository.findByGrantKey(grantKey).orElse(null);
            if (existingBucket == null || !Objects.equals(existingBucket.getUserId(), userId)
                    || existingBucket.getBucketType() != CreditBucketType.TOP_UP
                    || !Objects.equals(existingBucket.getGrantedAmount(), amount)
                    || existingBucket.getExpiresAt() == null) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            return existing;
        }

        UUID bucketId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        long balanceSnapshot = wallet.getBalance() + amount;
        String description = "Pro 크레딧 충전";
        bucketRepository.save(CreditBucket.builder()
                .bucketId(bucketId).userId(userId).bucketType(CreditBucketType.TOP_UP)
                .grantKey(grantKey).grantedAmount(amount).availableAmount(amount).reservedAmount(0L)
                .grantedAt(grantedAt).expiresAt(grantedAt.plusMonths(1)).build());
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(eventId).userId(userId).eventType(CreditEventType.GRANT)
                .status(CreditEventStatus.SETTLED).requestedAmount(amount).committedAmount(amount)
                .releasedAmount(0L).balanceSnapshot(balanceSnapshot).idempotencyKey(grantKey)
                .referenceId(purchaseId).description(description)
                .settlementReason(CreditSettlementReason.SUCCESS).settledAt(grantedAt).build());
        allocationRepository.save(CreditAllocation.builder()
                .allocationId(UUID.randomUUID()).userId(userId).creditEventId(eventId)
                .creditBucketId(bucketId).allocatedAmount(amount).committedAmount(amount).releasedAmount(0L).build());
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.CHARGE).status(CreditStatus.SUCCESS).amount(amount)
                .balanceSnapshot(balanceSnapshot).description(description).referenceId(purchaseId).build());
        wallet.addBalance(amount, history.getId());
        return event;
    }

    @Transactional
    public Optional<CreditEvent> prepareTopUpRefund(
            UUID userId, UUID purchaseId, UUID attemptId, LocalDateTime requestedAt) {
        if (userId == null || purchaseId == null || attemptId == null || requestedAt == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditBucket bucket = bucketRepository.findByGrantKeyForUpdate(TOP_UP_GRANT_PREFIX + purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String refundKey = refundKey(purchaseId, attemptId);
        eventRepository.lockIdempotencyKey(refundKey);
        Optional<CreditEvent> duplicate = eventRepository.findByIdempotencyKey(refundKey);
        if (duplicate.isPresent()) return duplicate;
        if (bucket.getExpiresAt() == null || !bucket.getExpiresAt().isAfter(requestedAt)) {
            throw new BusinessException(ErrorCode.CREDIT_EXPIRED);
        }
        if (!bucket.getUserId().equals(userId) || bucket.getBucketType() != CreditBucketType.TOP_UP
                || bucket.getReservedAmount() != 0L || bucket.getRefundHeldAmount() != 0L
                || !bucket.getAvailableAmount().equals(bucket.getGrantedAmount())) {
            return Optional.empty();
        }

        long amount = bucket.holdUnusedTopUpForRefund();
        long balanceSnapshot = wallet.getBalance() - amount;
        UUID eventId = UUID.randomUUID();
        String description = "미사용 충전 크레딧 환불 보류";
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.PURCHASE_REFUND).status(CreditStatus.SUCCESS).amount(-amount)
                .balanceSnapshot(balanceSnapshot).description(description).referenceId(purchaseId).build());
        wallet.removeBalance(amount, history.getId());
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(eventId).userId(userId).eventType(CreditEventType.PURCHASE_REFUND)
                .status(CreditEventStatus.RESERVED).requestedAmount(amount).committedAmount(0L)
                .releasedAmount(0L).balanceSnapshot(balanceSnapshot).idempotencyKey(refundKey)
                .referenceId(purchaseId).description(description).build());
        allocationRepository.save(CreditAllocation.builder()
                .allocationId(UUID.randomUUID()).userId(userId).creditEventId(eventId)
                .creditBucketId(bucket.getBucketId()).allocatedAmount(amount).committedAmount(0L).releasedAmount(0L).build());
        return Optional.of(event);
    }

    @Transactional
    public CreditEvent completeTopUpRefund(
            UUID userId, UUID purchaseId, UUID attemptId, LocalDateTime completedAt) {
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditBucket bucket = bucketRepository.findByGrantKeyForUpdate(TOP_UP_GRANT_PREFIX + purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        CreditEvent event = refundEventForUpdate(purchaseId, attemptId);
        if (event.isSettled()) {
            if (event.getSettlementReason() != CreditSettlementReason.SUCCESS) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            return event;
        }
        bucket.completeTopUpRefundHold();
        CreditAllocation allocation = allocationRepository.findByCreditEventIdForUpdate(event.getEventId()).getFirst();
        allocation.settle(event.getRequestedAmount(), 0L);
        event.settle(event.getRequestedAmount(), 0L, CreditSettlementReason.SUCCESS, completedAt);
        return event;
    }

    @Transactional
    public CreditEvent compensateTopUpRefund(
            UUID userId, UUID purchaseId, UUID attemptId, LocalDateTime compensatedAt) {
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditBucket bucket = bucketRepository.findByGrantKeyForUpdate(TOP_UP_GRANT_PREFIX + purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        CreditEvent event = refundEventForUpdate(purchaseId, attemptId);
        if (event.isSettled()) {
            if (event.getSettlementReason() != CreditSettlementReason.CANCELLED) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            return event;
        }
        long amount = bucket.releaseTopUpRefundHold();
        long balanceSnapshot = wallet.getBalance() + amount;
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.REFUND).status(CreditStatus.SUCCESS).amount(amount)
                .balanceSnapshot(balanceSnapshot).description("충전 환불 실패 보류 복구")
                .referenceId(purchaseId).build());
        wallet.addBalance(amount, history.getId());
        CreditAllocation allocation = allocationRepository.findByCreditEventIdForUpdate(event.getEventId()).getFirst();
        allocation.settle(0L, amount);
        event.settle(0L, amount, CreditSettlementReason.CANCELLED, compensatedAt);
        return event;
    }

    private CreditEvent refundEventForUpdate(UUID purchaseId, UUID attemptId) {
        CreditEvent snapshot = eventRepository.findByIdempotencyKey(refundKey(purchaseId, attemptId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return eventRepository.findByIdForUpdate(snapshot.getEventId()).orElseThrow();
    }

    private String refundKey(UUID purchaseId, UUID attemptId) {
        return TOP_UP_REFUND_PREFIX + purchaseId + ":" + attemptId;
    }

    @Transactional
    public Optional<CreditEvent> preparePlanRefund(
            UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
            UUID attemptId, LocalDateTime requestedAt) {
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        Optional<CreditBucket> bucketOptional = bucketRepository.findByGrantKeyForUpdate(
                PLAN_GRANT_PREFIX + subscriptionId + ":" + periodIndex);
        if (bucketOptional.isEmpty()) return Optional.empty();
        CreditBucket bucket = bucketOptional.get();
        String refundKey = subscriptionRefundKey(subscriptionId, periodId, attemptId);
        eventRepository.lockIdempotencyKey(refundKey);
        Optional<CreditEvent> duplicate = eventRepository.findByIdempotencyKey(refundKey);
        if (duplicate.isPresent()) return duplicate;
        if (!bucket.getUserId().equals(userId) || bucket.getBucketType() != CreditBucketType.PRO_PLAN
                || bucket.getReservedAmount() != 0L || bucket.getRefundHeldAmount() != 0L
                || !bucket.getAvailableAmount().equals(bucket.getGrantedAmount())) {
            return Optional.empty();
        }
        long amount = bucket.holdUnusedPlanForRefund();
        long balanceSnapshot = wallet.getBalance() - amount;
        String description = "미사용 구독 회차 크레딧 환불 보류";
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.SUBSCRIPTION_REFUND).status(CreditStatus.SUCCESS).amount(-amount)
                .balanceSnapshot(balanceSnapshot).description(description).referenceId(subscriptionId).build());
        wallet.removeBalance(amount, history.getId());
        UUID eventId = UUID.randomUUID();
        CreditEvent event = eventRepository.save(CreditEvent.builder()
                .eventId(eventId).userId(userId).eventType(CreditEventType.SUBSCRIPTION_REFUND)
                .status(CreditEventStatus.RESERVED).requestedAmount(amount).committedAmount(0L).releasedAmount(0L)
                .balanceSnapshot(balanceSnapshot).idempotencyKey(refundKey).referenceId(subscriptionId)
                .description(description).build());
        allocationRepository.save(CreditAllocation.builder()
                .allocationId(UUID.randomUUID()).userId(userId).creditEventId(eventId)
                .creditBucketId(bucket.getBucketId()).allocatedAmount(amount).build());
        return Optional.of(event);
    }

    @Transactional
    public Optional<CreditEvent> completePlanRefund(
            UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
            UUID attemptId, LocalDateTime completedAt) {
        Optional<CreditEvent> snapshot = eventRepository.findByIdempotencyKey(
                subscriptionRefundKey(subscriptionId, periodId, attemptId));
        if (snapshot.isEmpty()) return Optional.empty();
        userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditBucket bucket = bucketRepository.findByGrantKeyForUpdate(
                PLAN_GRANT_PREFIX + subscriptionId + ":" + periodIndex).orElseThrow();
        CreditEvent event = eventRepository.findByIdForUpdate(snapshot.get().getEventId()).orElseThrow();
        if (event.isSettled()) return Optional.of(event);
        bucket.completePlanRefundHold();
        CreditAllocation allocation = allocationRepository.findByCreditEventIdForUpdate(event.getEventId()).getFirst();
        allocation.settle(event.getRequestedAmount(), 0L);
        event.settle(event.getRequestedAmount(), 0L, CreditSettlementReason.SUCCESS, completedAt);
        return Optional.of(event);
    }

    @Transactional
    public Optional<CreditEvent> compensatePlanRefund(
            UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
            UUID attemptId, LocalDateTime compensatedAt) {
        Optional<CreditEvent> snapshot = eventRepository.findByIdempotencyKey(
                subscriptionRefundKey(subscriptionId, periodId, attemptId));
        if (snapshot.isEmpty()) return Optional.empty();
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED));
        CreditBucket bucket = bucketRepository.findByGrantKeyForUpdate(
                PLAN_GRANT_PREFIX + subscriptionId + ":" + periodIndex).orElseThrow();
        CreditEvent event = eventRepository.findByIdForUpdate(snapshot.get().getEventId()).orElseThrow();
        if (event.isSettled()) return Optional.of(event);
        long amount = bucket.releasePlanRefundHold();
        long balanceSnapshot = wallet.getBalance() + amount;
        CreditHistory history = historyRepository.save(CreditHistory.builder()
                .userId(userId).type(CreditType.REFUND).status(CreditStatus.SUCCESS).amount(amount)
                .balanceSnapshot(balanceSnapshot).description("구독 환불 실패 보류 복구")
                .referenceId(subscriptionId).build());
        wallet.addBalance(amount, history.getId());
        CreditAllocation allocation = allocationRepository.findByCreditEventIdForUpdate(event.getEventId()).getFirst();
        allocation.settle(0L, amount);
        event.settle(0L, amount, CreditSettlementReason.CANCELLED, compensatedAt);
        return Optional.of(event);
    }

    private String subscriptionRefundKey(UUID subscriptionId, UUID periodId, UUID attemptId) {
        return SUBSCRIPTION_REFUND_PREFIX + subscriptionId + ":" + periodId + ":" + attemptId;
    }
}
