package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BillingAuthorizationService {
    private final BillingAuthorizationTransactionService transactionService;
    private final TossPaymentsClient tossClient;

    public AuthorizationResult authorize(UUID userId, UUID sessionId, String authKey, String customerKey) {
        BillingAuthorizationTransactionService.Claim claim = transactionService.claim(userId, sessionId, customerKey);
        if (claim.outcome() != BillingAuthorizationTransactionService.ClaimOutcome.CLAIMED) {
            return new AuthorizationResult(toStatus(claim.outcome()), null);
        }
        TossPaymentsClient.BillingAuthorization authorization;
        try {
            authorization = tossClient.issueBillingKey(authKey, claim.customerKey());
        } catch (TossPaymentFailure failure) {
            BillingCheckoutStatus status = failure.category() == TossPaymentFailure.Category.PERMANENT
                    ? BillingCheckoutStatus.FAILED : BillingCheckoutStatus.REVIEW_REQUIRED;
            transactionService.recordFailure(userId, sessionId, status, failure.providerCode());
            return new AuthorizationResult(status, null);
        }
        if (!claim.customerKey().equals(authorization.customerKey())) {
            return compensateFailure(userId, sessionId, authorization.billingKey(), "CUSTOMER_KEY_MISMATCH");
        }
        try {
            BillingAuthorizationTransactionService.Finalization finalization = transactionService.finalizeSuccess(
                    userId, sessionId, authorization.billingKey(), authorization.customerKey(),
                    authorization.cardCompany(), authorization.cardNumber());
            return new AuthorizationResult(finalization.status(), finalization.paymentMethodId());
        } catch (RuntimeException failure) {
            return compensateFailure(userId, sessionId, authorization.billingKey(), "FINALIZE_FAILED");
        }
    }

    private AuthorizationResult compensateFailure(UUID userId, UUID sessionId, String billingKey, String code) {
        try {
            tossClient.deleteBillingKey(billingKey);
            transactionService.recordFailure(userId, sessionId, BillingCheckoutStatus.FAILED, code);
            return new AuthorizationResult(BillingCheckoutStatus.FAILED, null);
        } catch (RuntimeException compensationFailure) {
            transactionService.recordFailure(userId, sessionId, BillingCheckoutStatus.REVIEW_REQUIRED,
                    code + "_COMPENSATION_FAILED");
            return new AuthorizationResult(BillingCheckoutStatus.REVIEW_REQUIRED, null);
        }
    }

    private static BillingCheckoutStatus toStatus(BillingAuthorizationTransactionService.ClaimOutcome outcome) {
        return switch (outcome) {
            case AUTHENTICATED -> BillingCheckoutStatus.AUTHENTICATED;
            case CONFIRMING -> BillingCheckoutStatus.CONFIRMING;
            case REVIEW_REQUIRED -> BillingCheckoutStatus.REVIEW_REQUIRED;
            case CLAIMED -> BillingCheckoutStatus.CONFIRMING;
        };
    }

    public record AuthorizationResult(BillingCheckoutStatus status, UUID paymentMethodId) { }
}
