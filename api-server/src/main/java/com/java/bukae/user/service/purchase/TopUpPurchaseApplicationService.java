package com.java.bukae.user.service.purchase;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.payment.PaymentPort;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.Optional;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class TopUpPurchaseApplicationService {
    private final BillingProperties billingProperties;
    private final CreditPolicyCatalogV1 catalog;
    private final TopUpEligibilityService eligibilityService;
    private final TopUpPurchaseRepository purchaseRepository;
    private final PaymentPort paymentPort;
    private final TopUpPurchaseTransactionService transactionService;
    private final Clock applicationClock;
    private final AccountLifecycleFence lifecycleFence;

    @Transactional
    public TopUpPurchase request(UUID userId, String idempotencyKey) {
        if (!billingProperties.purchaseEnabled()) {
            throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        }
        if (userId == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        lifecycleFence.lockActive(userId);
        purchaseRepository.lockIdempotencyKey(idempotencyKey);
        TopUpPurchase duplicate = purchaseRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (duplicate != null) {
            if (!duplicate.getUserId().equals(userId)) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            return duplicate;
        }

        LocalDateTime now = now();
        Subscription subscription = eligibilityService.requireEligibleForUpdate(userId, now);
        CreditPolicyCatalogV1.TopUpProduct product = catalog.topUp();
        UUID purchaseId = UUID.randomUUID();
        TopUpPurchase purchase = purchaseRepository.save(TopUpPurchase.builder()
                .purchaseId(purchaseId).userId(userId)
                .qualifyingSubscriptionId(subscription.getSubscriptionId())
                .status(TopUpPurchaseStatus.CREATED).policyVersion(catalog.version())
                .priceKrw(product.priceKrw()).creditAmount(product.credits())
                .idempotencyKey(idempotencyKey).build());
        purchase.attachPaymentReference(paymentPort.initialize(purchaseId, product.priceKrw()));
        return purchase;
    }

    /**
     * Creates the local purchase row for a Toss one-time checkout without
     * calling the legacy/manual payment port.  The caller owns the lifecycle
     * fence and qualifying-subscription lock.
     */
    @Transactional
    public TopUpPurchase createForBillingCheckout(
            UUID userId,
            BillingProductCode productCode,
            UUID qualifyingSubscriptionId,
            UUID checkoutSessionId,
            String providerOrderId,
            LocalDateTime now
    ) {
        boolean servicePass = productCode == BillingProductCode.SERVICE_PASS_7000;
        if (userId == null || productCode == null || !productCode.isTopUpProduct()
                || (!servicePass && qualifyingSubscriptionId == null)
                || (servicePass && qualifyingSubscriptionId != null) || checkoutSessionId == null
                || providerOrderId == null || providerOrderId.isBlank() || now == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        String idempotencyKey = "billing-checkout:" + checkoutSessionId;
        purchaseRepository.lockIdempotencyKey(idempotencyKey);
        TopUpPurchase duplicate = purchaseRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (duplicate != null) {
            if (!userId.equals(duplicate.getUserId())
                    || !Objects.equals(qualifyingSubscriptionId, duplicate.getQualifyingSubscriptionId())
                    || (duplicate.getPaymentReference() != null
                    && !providerOrderId.equals(duplicate.getPaymentReference()))) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
            return duplicate;
        }
        CreditPolicyCatalogV1.TopUpProduct product = catalog.topUp();
        return purchaseRepository.save(TopUpPurchase.builder()
                .purchaseId(UUID.randomUUID())
                .userId(userId)
                .qualifyingSubscriptionId(qualifyingSubscriptionId)
                .status(TopUpPurchaseStatus.CREATED)
                .policyVersion(catalog.version())
                .priceKrw(product.priceKrw())
                .creditAmount(product.credits())
                .idempotencyKey(idempotencyKey)
                .build());
    }

    public Optional<CreditEvent> settle(UUID purchaseId, String paymentReference) {
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        return transactionService.settle(purchaseId, paymentReference, payment, now());
    }

    public CreditEvent requestRefund(UUID purchaseId, String paymentReference) {
        TopUpRefundPreparation preparation = transactionService.prepareRefund(purchaseId, paymentReference, now());
        RefundOutcome outcome;
        try {
            outcome = paymentPort.refund(
                    paymentReference, preparation.priceKrw(), preparation.attemptId());
        } catch (RuntimeException exception) {
            transactionService.markRefundReviewRequired(
                    purchaseId, paymentReference, "PROVIDER_REFUND_CALL_EXCEPTION");
            return preparation.event();
        }
        if (outcome == RefundOutcome.SUCCEEDED) {
            try {
                return transactionService.completeRefund(purchaseId, paymentReference, now());
            } catch (RuntimeException exception) {
                transactionService.markRefundReviewRequired(
                        purchaseId, paymentReference, "PROVIDER_REFUNDED_DB_FINALIZE_FAILED");
                return preparation.event();
            }
        }
        if (outcome == RefundOutcome.FAILED) {
            return transactionService.compensateRefund(purchaseId, paymentReference, now());
        }
        transactionService.markRefundReviewRequired(purchaseId, paymentReference, "PROVIDER_REFUND_UNKNOWN");
        return preparation.event();
    }

    public TopUpPurchase refund(UUID purchaseId, String paymentReference) {
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        return transactionService.handleProviderRefunded(purchaseId, paymentReference, payment, now());
    }

    public TopUpPurchase fail(UUID purchaseId, String paymentReference) {
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        return transactionService.fail(purchaseId, paymentReference, payment);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
