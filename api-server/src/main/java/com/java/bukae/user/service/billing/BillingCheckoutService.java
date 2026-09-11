package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.config.TossPaymentsProperties;
import com.java.bukae.user.dto.billing.BillingCheckoutSessionResponse;
import com.java.bukae.user.dto.billing.BillingCheckoutStatusResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingCustomerKeyFactory;
import com.java.bukae.user.service.purchase.TopUpEligibilityService;
import com.java.bukae.user.service.purchase.TopUpPurchaseApplicationService;
import com.java.bukae.user.entity.subscription.Subscription;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BillingCheckoutService {
    private static final String PROVIDER = "TOSS";
    private static final String CURRENCY = "KRW";
    private static final long SESSION_TTL_SECONDS = 30 * 60L;

    private final BillingProperties billingProperties;
    private final TossPaymentsProperties tossPaymentsProperties;
    private final CreditPolicyCatalogV1 catalog;
    private final BillingCheckoutSessionRepository sessionRepository;
    private final AccountLifecycleFence lifecycleFence;
    private final BillingCustomerKeyFactory customerKeyFactory;
    private final TopUpEligibilityService topUpEligibilityService;
    private final TopUpPurchaseApplicationService topUpPurchaseApplicationService;
    private final Clock applicationClock;

    @Transactional
    public BillingCheckoutSessionResponse createSession(
            UUID userId, BillingProductCode productCode, String idempotencyKey) {
        requirePurchaseEnabled(userId, productCode, idempotencyKey);
        lifecycleFence.lockActive(userId);

        String lockKey = userId + ":" + idempotencyKey;
        sessionRepository.lockIdempotencyKey(lockKey);
        var existing = sessionRepository.findByUserIdAndIdempotencyKeyForUpdate(userId, idempotencyKey);
        if (existing.isPresent()) {
            BillingCheckoutSession found = existing.get();
            if (found.getProductCode() != productCode) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            return toSessionResponse(found);
        }

        Instant now = applicationClock.instant();
        LocalDateTime expiresAt = LocalDateTime.ofInstant(
                now.plusSeconds(SESSION_TTL_SECONDS), ApplicationClockConfig.SEOUL_ZONE);
        Subscription qualifyingSubscription = null;
        if (productCode == BillingProductCode.TOP_UP_7000) {
            qualifyingSubscription = topUpEligibilityService.requireEligibleForUpdate(
                    userId, LocalDateTime.ofInstant(now, ApplicationClockConfig.SEOUL_ZONE));
        }
        UUID checkoutSessionId = UUID.randomUUID();
        BillingCheckoutSession session = sessionRepository.save(BillingCheckoutSession.builder()
                .checkoutSessionId(checkoutSessionId)
                .userId(userId)
                .productCode(productCode)
                .flow(flow(productCode))
                .provider(PROVIDER)
                .customerKey(customerKeyFactory.forUser(userId))
                .providerOrderId(newProviderOrderId())
                .amountKrw(catalog.priceKrw(productCode))
                .currency(CURRENCY)
                .idempotencyKey(idempotencyKey)
                .status(BillingCheckoutStatus.CREATED)
                .expiresAt(expiresAt)
                .build());
        if (productCode.isTopUpProduct()) {
            topUpPurchaseApplicationService.createForBillingCheckout(
                    userId,
                    productCode,
                    qualifyingSubscription == null ? null : qualifyingSubscription.getSubscriptionId(),
                    checkoutSessionId,
                    session.getProviderOrderId(),
                    LocalDateTime.ofInstant(now, ApplicationClockConfig.SEOUL_ZONE));
        }
        return toSessionResponse(session);
    }

    @Transactional(readOnly = true)
    public BillingCheckoutStatusResponse getSession(UUID userId, UUID checkoutSessionId) {
        if (userId == null || checkoutSessionId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        BillingCheckoutSession session = sessionRepository.findById(checkoutSessionId)
                .filter(found -> userId.equals(found.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return toStatusResponse(session);
    }

    private void requirePurchaseEnabled(UUID userId, BillingProductCode productCode, String idempotencyKey) {
        if (!billingProperties.tossEnabled()) {
            throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        }
        if (userId == null || productCode == null || idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > 200) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        if (productCode != BillingProductCode.PRO_MONTHLY
                && productCode != BillingProductCode.PRO_SIX_MONTH
                && !productCode.isTopUpProduct()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private BillingCheckoutSessionResponse toSessionResponse(BillingCheckoutSession session) {
        return new BillingCheckoutSessionResponse(
                session.getCheckoutSessionId(),
                session.getProvider(),
                session.getFlow(),
                tossPaymentsProperties.clientKey(),
                session.getCustomerKey(),
                session.getProviderOrderId(),
                orderName(session.getProductCode()),
                session.getAmountKrw(),
                session.getCurrency(),
                returnUrl("success", session.getCheckoutSessionId()),
                returnUrl("fail", session.getCheckoutSessionId()),
                toInstant(session.getExpiresAt()));
    }

    private BillingCheckoutStatusResponse toStatusResponse(BillingCheckoutSession session) {
        return new BillingCheckoutStatusResponse(
                session.getCheckoutSessionId(),
                session.getProvider(),
                session.getFlow(),
                session.getStatus(),
                tossPaymentsProperties.clientKey(),
                session.getCustomerKey(),
                session.getProviderOrderId(),
                orderName(session.getProductCode()),
                session.getAmountKrw(),
                session.getCurrency(),
                returnUrl("success", session.getCheckoutSessionId()),
                returnUrl("fail", session.getCheckoutSessionId()),
                toInstant(session.getExpiresAt()),
                session.getFailureCode());
    }

    private BillingFlow flow(BillingProductCode productCode) {
        return productCode.isTopUpProduct()
                ? BillingFlow.ONE_TIME_PAYMENT : BillingFlow.BILLING_AUTH;
    }

    private String orderName(BillingProductCode productCode) {
        return switch (productCode) {
            case PRO_MONTHLY -> "Bukae Pro 월간";
            case PRO_SIX_MONTH -> "Bukae Pro 6개월";
            case TOP_UP_7000 -> "Bukae Pro 크레딧 7,000 충전";
            case SERVICE_PASS_7000 -> "Bukae 서비스 이용권 23회";
        };
    }

    private String returnUrl(String suffix, UUID checkoutSessionId) {
        String base = tossPaymentsProperties.returnBaseUrl().toString().replaceFirst("/+$", "");
        return base + "/" + suffix + "?checkoutSessionId=" + checkoutSessionId;
    }

    private Instant toInstant(LocalDateTime value) {
        return value.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant();
    }

    private String newProviderOrderId() {
        return "bukae_" + UUID.randomUUID().toString().replace("-", "");
    }
}
