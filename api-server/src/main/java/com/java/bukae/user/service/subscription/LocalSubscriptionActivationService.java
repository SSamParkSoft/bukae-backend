package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.SubscriptionProductCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

@Service
@Profile({"local", "test"})
@RequiredArgsConstructor
public class LocalSubscriptionActivationService {
    private static final EnumSet<SubscriptionStatus> ACTIVE_STATUSES =
            EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCEL_SCHEDULED,
                    SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED);

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionProductCatalog catalog;
    private final Clock applicationClock;

    @Transactional
    public SubscriptionActivationResult activate(UUID userId, ProductCode productCode) {
        if (userId == null || productCode == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        if (subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 진행 중인 Pro 구독이 있습니다.");
        }

        ProductSnapshot snapshot = snapshot(productCode);
        LocalDateTime activatedAt = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        UUID subscriptionId = UUID.randomUUID();
        Subscription subscription = subscriptionRepository.save(Subscription.builder()
                .subscriptionId(subscriptionId)
                .userId(userId)
                .productCode(productCode)
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(activatedAt)
                .serviceEndAt(activatedAt.plusMonths(snapshot.termMonths()))
                .totalPriceKrw(snapshot.priceKrw())
                .termMonths(snapshot.termMonths())
                .policyVersion(catalog.version())
                .build());
        return new SubscriptionActivationResult(subscription);
    }

    private ProductSnapshot snapshot(ProductCode code) {
        if (code == ProductCode.PRO_MONTHLY) {
            SubscriptionProductCatalog.ProProduct plan = catalog.proMonthly();
            return new ProductSnapshot(plan.priceKrw(), plan.termMonths());
        }
        SubscriptionProductCatalog.ProProduct plan = catalog.proSixMonth();
        return new ProductSnapshot(plan.priceKrw(), plan.termMonths());
    }

    private record ProductSnapshot(long priceKrw, int termMonths) { }
}
