package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.CreditAllocation;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditSettlementReason;
import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditStatus;
import com.java.bukae.user.entity.credit.CreditType;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BetaCreditGrantService {

    private static final String GRANT_KEY_PREFIX = "beta:v1:";

    private final UserRepository userRepository;
    private final UserCreditRepository userCreditRepository;
    private final CreditBucketRepository creditBucketRepository;
    private final CreditEventRepository creditEventRepository;
    private final CreditAllocationRepository creditAllocationRepository;
    private final CreditHistoryRepository creditHistoryRepository;
    private final CreditPolicyCatalogV1 creditPolicyCatalog;

    @Transactional
    public UserCredit ensureGranted(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }

        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        boolean eligible = user.isBetaInitialGrantEligible();

        boolean walletCreated = userCreditRepository.insertIfAbsent(userId) == 1;
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));

        if (!eligible) {
            return wallet;
        }

        String grantKey = GRANT_KEY_PREFIX + userId;
        if (creditBucketRepository.existsByGrantKey(grantKey)) {
            return wallet;
        }
        if (!walletCreated) {
            throw new BusinessException(ErrorCode.CREDIT_STATE_MIGRATION_REQUIRED);
        }

        long grantAmount = creditPolicyCatalog.beta().initialCredits();
        LocalDateTime grantedAt = LocalDateTime.now();
        UUID bucketId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID referenceId = UUID.nameUUIDFromBytes(grantKey.getBytes(StandardCharsets.UTF_8));
        long balanceSnapshot = wallet.getBalance() + grantAmount;

        creditBucketRepository.save(CreditBucket.builder()
                .bucketId(bucketId)
                .userId(userId)
                .bucketType(CreditBucketType.BETA)
                .grantKey(grantKey)
                .grantedAmount(grantAmount)
                .availableAmount(grantAmount)
                .reservedAmount(0L)
                .grantedAt(grantedAt)
                .expiresAt(null)
                .build());

        creditEventRepository.save(CreditEvent.builder()
                .eventId(eventId)
                .userId(userId)
                .eventType(CreditEventType.GRANT)
                .status(CreditEventStatus.SETTLED)
                .requestedAmount(grantAmount)
                .committedAmount(grantAmount)
                .releasedAmount(0L)
                .balanceSnapshot(balanceSnapshot)
                .idempotencyKey(grantKey)
                .referenceId(referenceId)
                .description("Beta v1 최초 크레딧 지급")
                .settlementReason(CreditSettlementReason.SUCCESS)
                .settledAt(grantedAt)
                .build());

        creditAllocationRepository.save(CreditAllocation.builder()
                .allocationId(UUID.randomUUID())
                .userId(userId)
                .creditEventId(eventId)
                .creditBucketId(bucketId)
                .allocatedAmount(grantAmount)
                .committedAmount(grantAmount)
                .releasedAmount(0L)
                .build());

        CreditHistory history = creditHistoryRepository.save(CreditHistory.builder()
                .userId(userId)
                .type(CreditType.EVENT)
                .status(CreditStatus.SUCCESS)
                .amount(grantAmount)
                .balanceSnapshot(balanceSnapshot)
                .description("Beta v1 최초 크레딧 지급")
                .referenceId(referenceId)
                .build());

        wallet.addBalance(grantAmount, history.getId());
        return wallet;
    }
}
