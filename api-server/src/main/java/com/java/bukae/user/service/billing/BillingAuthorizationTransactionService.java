package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.TossPaymentsProperties;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BillingAuthorizationTransactionService {
    private static final String PROVIDER = "TOSS";
    private static final String CUSTOMER_KEY_MISMATCH = "CUSTOMER_KEY_MISMATCH";

    private final BillingCheckoutSessionRepository sessionRepository;
    private final BillingPaymentMethodRepository paymentMethodRepository;
    private final AccountLifecycleFence lifecycleFence;
    private final BillingKeyCipher cipher;
    private final TossPaymentsProperties tossPaymentsProperties;
    private final Clock applicationClock;

    @Transactional
    public Claim claim(UUID userId, UUID sessionId, String customerKey) {
        requireIds(userId, sessionId);
        requireText(customerKey, "customer key");
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockSession(userId, sessionId);
        validateSession(session, customerKey);
        if (session.getStatus() == BillingCheckoutStatus.PAID) {
            return new Claim(ClaimOutcome.AUTHENTICATED, sessionId, session.getCustomerKey());
        }
        if (!notExpired(session)) {
            session.expire();
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return switch (session.getStatus()) {
            case CREATED -> {
                session.beginConfirm();
                yield new Claim(ClaimOutcome.CLAIMED, sessionId, session.getCustomerKey());
            }
            case AUTHENTICATED -> new Claim(ClaimOutcome.AUTHENTICATED, sessionId, session.getCustomerKey());
            case CONFIRMING -> new Claim(ClaimOutcome.CONFIRMING, sessionId, session.getCustomerKey());
            case REVIEW_REQUIRED -> new Claim(ClaimOutcome.REVIEW_REQUIRED, sessionId, session.getCustomerKey());
            default -> throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        };
    }

    @Transactional
    public Finalization finalizeSuccess(
            UUID userId, UUID sessionId, String billingKey, String providerCustomerKey,
            String cardCompany, String cardNumber) {
        requireIds(userId, sessionId);
        requireText(billingKey, "billing key");
        requireText(providerCustomerKey, "provider customer key");
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockSession(userId, sessionId);
        validateSession(session, session.getCustomerKey());
        if (!session.getCustomerKey().equals(providerCustomerKey)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT, CUSTOMER_KEY_MISMATCH);
        }
        if (!notExpired(session)) {
            session.markReviewRequired("BILLING_AUTH_EXPIRED");
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        OptionalMethod existing = findLinked(sessionId);
        if (existing.method != null && session.getStatus() == BillingCheckoutStatus.AUTHENTICATED) {
            return new Finalization(BillingCheckoutStatus.AUTHENTICATED, existing.method.getPaymentMethodId());
        }
        if (session.getStatus() != BillingCheckoutStatus.CONFIRMING) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }

        paymentMethodRepository.findActiveByUserIdAndProviderForUpdate(userId, PROVIDER)
                .ifPresent(method -> {
                    method.disable(now());
                    paymentMethodRepository.flush();
                });
        BillingPaymentMethod method = BillingPaymentMethod.builder()
                .paymentMethodId(UUID.randomUUID())
                .userId(userId)
                .checkoutSessionId(sessionId)
                .provider(PROVIDER)
                .customerKey(session.getCustomerKey())
                .billingKeyCiphertext(cipher.encrypt(billingKey))
                .encryptionKeyVersion(tossPaymentsProperties.encryptionKeyVersion())
                .status("ACTIVE")
                .cardCompany(cardCompany)
                .cardNumberMasked(mask(cardNumber))
                .active(true)
                .registeredAt(now())
                .build();
        paymentMethodRepository.save(method);
        session.markAuthenticated();
        return new Finalization(BillingCheckoutStatus.AUTHENTICATED, method.getPaymentMethodId());
    }

    @Transactional
    public void recordFailure(UUID userId, UUID sessionId, BillingCheckoutStatus target, String code) {
        requireIds(userId, sessionId);
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockSession(userId, sessionId);
        if (!userId.equals(session.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (target == BillingCheckoutStatus.REVIEW_REQUIRED) session.markReviewRequired(code);
        else session.markFailed(code);
    }

    private BillingCheckoutSession lockSession(UUID userId, UUID sessionId) {
        BillingCheckoutSession session = sessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!userId.equals(session.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
        return session;
    }

    private static void validateSession(BillingCheckoutSession session, String customerKey) {
        if (session.getFlow() != BillingFlow.BILLING_AUTH || !PROVIDER.equals(session.getProvider())
                || !session.getCustomerKey().equals(customerKey)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }

    private boolean notExpired(BillingCheckoutSession session) {
        return session.getExpiresAt() != null && session.getExpiresAt().isAfter(now());
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private OptionalMethod findLinked(UUID sessionId) {
        return new OptionalMethod(paymentMethodRepository.findByCheckoutSessionIdForUpdate(sessionId).orElse(null));
    }

    private static String mask(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        if (trimmed.matches("[0-9* -]{4,40}") && trimmed.contains("*")) return trimmed;
        String digits = trimmed.replaceAll("\\D", "");
        return digits.length() >= 4 ? "****" + digits.substring(digits.length() - 4) : "****";
    }

    private static void requireIds(UUID userId, UUID sessionId) {
        if (userId == null || sessionId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, name + " must not be blank");
    }

    private record OptionalMethod(BillingPaymentMethod method) { }

    public enum ClaimOutcome { CLAIMED, AUTHENTICATED, CONFIRMING, REVIEW_REQUIRED }
    public record Claim(ClaimOutcome outcome, UUID checkoutSessionId, String customerKey) { }
    public record Finalization(BillingCheckoutStatus status, UUID paymentMethodId) { }
}
