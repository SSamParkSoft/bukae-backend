package com.java.bukae.user.service.purchase;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.payment.PaymentPort;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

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

    @Transactional
    public TopUpPurchase request(UUID userId, String idempotencyKey) {
        if (!billingProperties.purchaseEnabled()) {
            throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        }
        if (userId == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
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

    public CreditEvent settle(UUID purchaseId, String paymentReference) {
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        return transactionService.settle(purchaseId, paymentReference, payment, now());
    }

    public CreditEvent refund(UUID purchaseId, String paymentReference) {
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        return transactionService.refund(purchaseId, paymentReference, payment, now());
    }

    public TopUpPurchase fail(UUID purchaseId, String paymentReference) {
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        return transactionService.fail(purchaseId, paymentReference, payment);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
