package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.billing.BillingRefundStatus;
import com.java.bukae.user.dto.billing.SubscriptionManagementResponse;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.subscription.SubscriptionCancellationService;
import com.java.bukae.user.service.subscription.SubscriptionRefundApplicationService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.time.Clock;
import java.time.LocalDateTime;
import com.java.bukae.config.ApplicationClockConfig;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SubscriptionManagementService {
    private final SubscriptionRepository subscriptionRepository;
    private final BillingPaymentMethodRepository paymentMethodRepository;
    private final SubscriptionCancellationService cancellationService;
    private final SubscriptionRefundApplicationService refundService;
    private final BillingPaymentMethodRemovalService paymentMethodRemovalService;
    private final CurrentSubscriptionStateService currentSubscriptionStateService;
    private final Clock applicationClock;

    @Autowired
    public SubscriptionManagementService(SubscriptionRepository subscriptionRepository,
                                         BillingPaymentMethodRepository paymentMethodRepository,
                                         SubscriptionCancellationService cancellationService,
                                         SubscriptionRefundApplicationService refundService,
                                         BillingPaymentMethodRemovalService paymentMethodRemovalService) {
        this(subscriptionRepository, paymentMethodRepository, cancellationService, refundService,
                paymentMethodRemovalService, null, null);
    }

    @Transactional(readOnly = true)
    public SubscriptionManagementResponse get(UUID userId, UUID subscriptionId) {
        if (userId == null || subscriptionId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return response(userId, subscription);
    }

    @Transactional(readOnly = true)
    public SubscriptionManagementResponse current(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return subscriptionRepository.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(userId,
                        Set.of(com.java.bukae.user.entity.subscription.SubscriptionStatus.ACTIVE,
                                com.java.bukae.user.entity.subscription.SubscriptionStatus.CANCEL_SCHEDULED,
                                com.java.bukae.user.entity.subscription.SubscriptionStatus.REFUND_PENDING,
                                com.java.bukae.user.entity.subscription.SubscriptionStatus.REVIEW_REQUIRED))
                .map(subscription -> response(userId, subscription))
                .or(() -> subscriptionRepository.findTopByUserIdOrderByServiceEndAtDesc(userId)
                        .map(subscription -> response(userId, subscription)))
                .orElse(null);
    }

    public SubscriptionManagementResponse cancel(UUID userId, UUID subscriptionId) {
        return response(userId, cancellationService.cancel(userId, subscriptionId));
    }

    public SubscriptionManagementResponse resume(UUID userId, UUID subscriptionId) {
        return response(userId, cancellationService.resume(userId, subscriptionId));
    }

    public SubscriptionManagementResponse requestRefund(UUID userId, UUID subscriptionId) {
        return response(userId, refundService.requestRefund(userId, subscriptionId));
    }

    public SubscriptionManagementResponse requestRefund(UUID userId, UUID subscriptionId,
                                                        long expectedAmountKrw) {
        return response(userId, refundService.requestRefund(userId, subscriptionId, expectedAmountKrw));
    }

    public BillingPaymentMethodRemovalService.RemovalResult removePaymentMethod(
            UUID userId, UUID paymentMethodId) {
        return paymentMethodRemovalService.remove(userId, paymentMethodId);
    }

    private SubscriptionManagementResponse response(UUID userId, Subscription subscription) {
        BillingPaymentMethod method = paymentMethodRepository.findTopByUserIdOrderByRegisteredAtDesc(userId)
                .orElse(null);
        boolean cancellationScheduled = subscription.getStatus()
                == com.java.bukae.user.entity.subscription.SubscriptionStatus.CANCEL_SCHEDULED;
        return new SubscriptionManagementResponse(
                subscription.getSubscriptionId(),
                subscription.getProductCode(),
                subscription.getStatus(),
                currentSubscriptionStateService == null
                        ? com.java.bukae.user.service.subscription.CurrentSubscriptionState.PRO
                        : currentSubscriptionStateService.state(userId, now()),
                subscription.getServiceEndAt(),
                subscription.getStatus() == com.java.bukae.user.entity.subscription.SubscriptionStatus.ACTIVE
                        ? subscription.getServiceEndAt() : null,
                cancellationScheduled,
                subscription.getCancelRequestedAt(),
                cancellationScheduled ? subscription.getServiceEndAt() : null,
                method == null ? null : paymentMethod(method),
                refund(subscription),
                method != null && !method.isActive());
    }

    private LocalDateTime now() {
        if (applicationClock == null) return LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private SubscriptionManagementResponse.PaymentMethodSummary paymentMethod(BillingPaymentMethod method) {
        return new SubscriptionManagementResponse.PaymentMethodSummary(
                method.getPaymentMethodId(), method.getProvider(), method.getStatus(),
                method.getCardCompany(), method.getCardNumberMasked(), !method.isActive());
    }

    private SubscriptionManagementResponse.RefundSummary refund(Subscription subscription) {
        SubscriptionRefundProviderStatus status = subscription.getRefundProviderStatus();
        if (status == null) {
            return new SubscriptionManagementResponse.RefundSummary(0L,
                    subscription.getRefundReviewReason() == null
                            ? BillingRefundStatus.NONE : BillingRefundStatus.REVIEW_REQUIRED,
                    subscription.getRefundReviewReason());
        }
        BillingRefundStatus publicStatus = switch (status) {
            case PREPARED, CALL_STARTED -> BillingRefundStatus.PROCESSING;
            case SUCCEEDED -> subscription.getStatus()
                    == com.java.bukae.user.entity.subscription.SubscriptionStatus.REVIEW_REQUIRED
                    ? BillingRefundStatus.REVIEW_REQUIRED : BillingRefundStatus.COMPLETED;
            case FAILED -> BillingRefundStatus.NONE;
            case UNKNOWN -> BillingRefundStatus.REVIEW_REQUIRED;
        };
        return new SubscriptionManagementResponse.RefundSummary(
                subscription.getRefundAmountKrw() == null ? 0L : subscription.getRefundAmountKrw(),
                publicStatus, subscription.getRefundReviewReason());
    }
}
