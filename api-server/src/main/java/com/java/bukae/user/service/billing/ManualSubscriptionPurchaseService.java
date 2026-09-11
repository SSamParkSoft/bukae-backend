package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.billing.SubscriptionPurchaseResponse;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.ManualPaymentAdapter;
import com.java.bukae.user.service.payment.PaymentPort;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import com.java.bukae.user.service.subscription.LocalSubscriptionActivationService;
import com.java.bukae.user.service.subscription.SubscriptionActivationResult;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

@Service
@Profile({"local", "test"})
@RequiredArgsConstructor
public class ManualSubscriptionPurchaseService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final BillingProperties billingProperties;
    private final CreditPolicyCatalogV1 catalog;
    private final PaymentTransactionRepository transactionRepository;
    private final PaymentPort paymentPort;
    private final ManualPaymentAdapter manualPaymentAdapter;
    private final LocalSubscriptionActivationService activationService;
    private final CreditLedgerService creditLedgerService;
    private final Clock applicationClock;
    private final AccountLifecycleFence lifecycleFence;

    @Transactional
    public SubscriptionPurchaseResponse purchase(UUID userId, ProductCode productCode, String idempotencyKey) {
        requireManualPurchaseEnabled(userId, productCode, idempotencyKey);
        lifecycleFence.lockActive(userId);

        transactionRepository.lockIdempotencyKey(idempotencyKey);
        var existing = transactionRepository.findByIdempotencyKeyForUpdate(idempotencyKey);
        existing.ifPresent(found -> {
            if (!found.getUserId().equals(userId)
                    || found.getProductCode() != billingProductCode(productCode)) {
                throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
            }
        });

        PaymentTransaction transaction = existing
                .orElseGet(() -> transactionRepository.save(PaymentTransaction.builder()
                        .paymentTransactionId(UUID.randomUUID())
                        .userId(userId)
                        .productCode(billingProductCode(productCode))
                        .status(PaymentTransactionStatus.CREATED)
                        .paymentOrigin(PaymentOrigin.MANUAL_TEST)
                        .amountKrw(priceOf(productCode))
                        .currency("KRW")
                        .idempotencyKey(idempotencyKey)
                        .statusChangedAt(now())
                        .build()));

        if (transaction.getStatus() == PaymentTransactionStatus.PAID) {
            return response(transaction, creditsOf(transaction.getProductCode()));
        }
        if (transaction.getStatus() != PaymentTransactionStatus.CREATED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }

        String paymentReference = transaction.getPaymentReference();
        if (paymentReference == null) {
            paymentReference = paymentPort.initialize(transaction.getPaymentTransactionId(), transaction.getAmountKrw());
            transaction.attachPaymentReference(paymentReference);
        }
        manualPaymentAdapter.markPaid(paymentReference);
        PaymentSnapshot payment = paymentPort.status(paymentReference);
        if (payment.status() != PaymentStatus.PAID || payment.amount() != transaction.getAmountKrw()
                || !"KRW".equals(payment.currency())) {
            transaction.markReviewRequired("MANUAL_PAYMENT_STATE_MISMATCH", now());
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }

        SubscriptionActivationResult activation = activationService.activate(userId, productCode);
        SubscriptionPeriod firstPeriod = activation.periods().getFirst();
        LocalDateTime now = now();
        creditLedgerService.grantPlan(
                userId,
                activation.subscription().getSubscriptionId(),
                firstPeriod.getPeriodIndex(),
                firstPeriod.getSubscriptionPeriodId(),
                firstPeriod.getCreditAmount(),
                firstPeriod.getPeriodEndAt(),
                now);
        firstPeriod.markGranted(now);
        transaction.markPaid(activation.subscription().getSubscriptionId(), now);

        return response(transaction, firstPeriod.getCreditAmount());
    }

    private void requireManualPurchaseEnabled(UUID userId, ProductCode productCode, String idempotencyKey) {
        if (!billingProperties.purchaseEnabled()
                || !"manual".equalsIgnoreCase(billingProperties.paymentAdapter())) {
            throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        }
        if (userId == null || productCode == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private long priceOf(ProductCode productCode) {
        return productCode == ProductCode.PRO_MONTHLY
                ? catalog.proMonthly().priceKrw()
                : catalog.proSixMonth().priceKrw();
    }

    private long creditsOf(ProductCode productCode) {
        return productCode == ProductCode.PRO_MONTHLY
                ? catalog.proMonthly().monthlyCredits()
                : catalog.proSixMonth().monthlyCredits();
    }

    private long creditsOf(BillingProductCode productCode) {
        return productCode == BillingProductCode.PRO_MONTHLY
                ? catalog.proMonthly().monthlyCredits()
                : catalog.proSixMonth().monthlyCredits();
    }

    private BillingProductCode billingProductCode(ProductCode productCode) {
        return BillingProductCode.valueOf(productCode.name());
    }

    private ProductCode subscriptionProductCode(BillingProductCode productCode) {
        if (productCode.isTopUpProduct()) {
            throw new IllegalStateException("top-up transaction cannot be returned as a subscription purchase");
        }
        return ProductCode.valueOf(productCode.name());
    }

    private SubscriptionPurchaseResponse response(PaymentTransaction transaction, long grantedCredits) {
        return new SubscriptionPurchaseResponse(
                transaction.getPaymentTransactionId(),
                transaction.getSubscriptionId(),
                subscriptionProductCode(transaction.getProductCode()),
                transaction.getStatus(),
                transaction.getAmountKrw(),
                grantedCredits);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), SEOUL);
    }
}
