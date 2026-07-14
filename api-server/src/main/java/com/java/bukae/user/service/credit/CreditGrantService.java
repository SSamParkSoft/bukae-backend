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

    private final BetaCreditGrantService betaCreditGrantService;
    private final CreditBucketRepository bucketRepository;
    private final CreditEventRepository eventRepository;
    private final CreditAllocationRepository allocationRepository;
    private final CreditHistoryRepository historyRepository;

    @Transactional
    public CreditEvent grantPlan(
            UUID userId,
            UUID subscriptionId,
            int periodIndex,
            UUID periodId,
            long amount,
            LocalDateTime grantedAt
    ) {
        if (userId == null || subscriptionId == null || periodId == null || periodIndex <= 0
                || amount <= 0 || grantedAt == null) {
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
            return existing;
        }

        UUID bucketId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        long balanceSnapshot = wallet.getBalance() + amount;
        String description = "Pro 구독 " + periodIndex + "회차 크레딧 지급";
        bucketRepository.save(CreditBucket.builder()
                .bucketId(bucketId).userId(userId).bucketType(CreditBucketType.PRO_PLAN)
                .grantKey(grantKey).grantedAmount(amount).availableAmount(amount).reservedAmount(0L)
                .grantedAt(grantedAt).expiresAt(grantedAt.plusMonths(3)).build());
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
}
