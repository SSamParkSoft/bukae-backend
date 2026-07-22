package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;

class BillingAuthorizationServiceTest {
    private static final UUID USER_ID = UUID.fromString("6e9d7e31-4fd0-4d77-bf20-9f22d11fd9e7");
    private static final UUID SESSION_ID = UUID.fromString("8f2a1fc6-6db0-45fd-82b5-688478d01a48");
    private static final String CUSTOMER_KEY = "bukae_c_customer";
    private static final String AUTH_KEY = "auth-key";

    private BillingAuthorizationTransactionService transactionService;
    private TossPaymentsClient tossClient;
    private BillingAuthorizationService service;

    @BeforeEach
    void setUp() {
        transactionService = mock(BillingAuthorizationTransactionService.class);
        tossClient = mock(TossPaymentsClient.class);
        service = new BillingAuthorizationService(transactionService, tossClient);
    }

    @Test
    void issueSuccessFinalizesWithoutReturningRawBillingKey() {
        given(transactionService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .willReturn(new BillingAuthorizationTransactionService.Claim(
                        BillingAuthorizationTransactionService.ClaimOutcome.CLAIMED,
                        SESSION_ID, CUSTOMER_KEY));
        given(tossClient.issueBillingKey(AUTH_KEY, CUSTOMER_KEY)).willReturn(
                new TossPaymentsClient.BillingAuthorization(
                        "billing-secret", CUSTOMER_KEY, "2026-07-22T10:00:00Z",
                        new TossPaymentsClient.Card("현대", "1234-****-****-5678")));
        given(transactionService.finalizeSuccess(
                eq(USER_ID), eq(SESSION_ID), eq("billing-secret"), eq(CUSTOMER_KEY),
                eq("현대"), eq("1234-****-****-5678")))
                .willReturn(new BillingAuthorizationTransactionService.Finalization(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));

        BillingAuthorizationService.AuthorizationResult result = service.authorize(
                USER_ID, SESSION_ID, AUTH_KEY, CUSTOMER_KEY);

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.AUTHENTICATED);
        assertThat(result.toString()).doesNotContain("billing-secret");
        verify(tossClient, never()).deleteBillingKey(any());
    }

    @Test
    void confirmingSessionDoesNotIssueAgain() {
        given(transactionService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .willReturn(new BillingAuthorizationTransactionService.Claim(
                        BillingAuthorizationTransactionService.ClaimOutcome.CONFIRMING,
                        SESSION_ID, CUSTOMER_KEY));

        BillingAuthorizationService.AuthorizationResult result = service.authorize(
                USER_ID, SESSION_ID, AUTH_KEY, CUSTOMER_KEY);

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.CONFIRMING);
        verifyNoInteractions(tossClient);
    }

    @Test
    void reviewRequiredSessionDoesNotIssueAgain() {
        given(transactionService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .willReturn(new BillingAuthorizationTransactionService.Claim(
                        BillingAuthorizationTransactionService.ClaimOutcome.REVIEW_REQUIRED,
                        SESSION_ID, CUSTOMER_KEY));

        BillingAuthorizationService.AuthorizationResult result = service.authorize(
                USER_ID, SESSION_ID, AUTH_KEY, CUSTOMER_KEY);

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        verifyNoInteractions(tossClient);
    }

    @Test
    void timeoutMarksReviewWithoutAutomaticRetry() {
        given(transactionService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .willReturn(new BillingAuthorizationTransactionService.Claim(
                        BillingAuthorizationTransactionService.ClaimOutcome.CLAIMED,
                        SESSION_ID, CUSTOMER_KEY));
        given(tossClient.issueBillingKey(AUTH_KEY, CUSTOMER_KEY))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));

        BillingAuthorizationService.AuthorizationResult result = service.authorize(
                USER_ID, SESSION_ID, AUTH_KEY, CUSTOMER_KEY);

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        verify(transactionService).recordFailure(USER_ID, SESSION_ID,
                BillingCheckoutStatus.REVIEW_REQUIRED, "NETWORK_TIMEOUT");
    }

    @Test
    void permanentProviderFailureMarksFailed() {
        given(transactionService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .willReturn(new BillingAuthorizationTransactionService.Claim(
                        BillingAuthorizationTransactionService.ClaimOutcome.CLAIMED,
                        SESSION_ID, CUSTOMER_KEY));
        given(tossClient.issueBillingKey(AUTH_KEY, CUSTOMER_KEY))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "INVALID_AUTH", 400));

        BillingAuthorizationService.AuthorizationResult result = service.authorize(
                USER_ID, SESSION_ID, AUTH_KEY, CUSTOMER_KEY);

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.FAILED);
        verify(transactionService).recordFailure(USER_ID, SESSION_ID,
                BillingCheckoutStatus.FAILED, "INVALID_AUTH");
    }

    @Test
    void providerCustomerMismatchAttemptsBillingKeyCompensationAndFailsClosed() {
        given(transactionService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .willReturn(new BillingAuthorizationTransactionService.Claim(
                        BillingAuthorizationTransactionService.ClaimOutcome.CLAIMED,
                        SESSION_ID, CUSTOMER_KEY));
        given(tossClient.issueBillingKey(AUTH_KEY, CUSTOMER_KEY)).willReturn(
                new TossPaymentsClient.BillingAuthorization(
                        "billing-secret", "different-customer", "2026-07-22T10:00:00Z", null));

        BillingAuthorizationService.AuthorizationResult result = service.authorize(
                USER_ID, SESSION_ID, AUTH_KEY, CUSTOMER_KEY);

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.FAILED);
        verify(tossClient).deleteBillingKey("billing-secret");
        verify(transactionService).recordFailure(USER_ID, SESSION_ID,
                BillingCheckoutStatus.FAILED, "CUSTOMER_KEY_MISMATCH");
        verify(transactionService, never()).finalizeSuccess(any(), any(), any(), any(), any(), any());
    }
}
