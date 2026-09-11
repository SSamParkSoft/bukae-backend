package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.billing.SubscriptionPurchaseResponse;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.ManualPaymentAdapter;
import com.java.bukae.user.service.payment.PaymentPort;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.subscription.LocalSubscriptionActivationService;
import com.java.bukae.user.service.subscription.SubscriptionActivationResult;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.inOrder;

class ManualSubscriptionPurchaseServiceTest {

    @Test
    void purchase_shouldActivateProAndGrantFirstPeriodExactlyOnce() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        PaymentPort paymentPort = mock(PaymentPort.class);
        ManualPaymentAdapter manualPaymentAdapter = mock(ManualPaymentAdapter.class);
        LocalSubscriptionActivationService activationService = mock(LocalSubscriptionActivationService.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        PaymentTransaction transaction = newTransaction(userId, ProductCode.PRO_SIX_MONTH, "purchase-1", 41_400L);
        Subscription subscription = Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_SIX_MONTH)
                .status(com.java.bukae.user.entity.subscription.SubscriptionStatus.ACTIVE)
                .serviceStartAt(LocalDateTime.of(2026, 7, 15, 13, 0))
                .serviceEndAt(LocalDateTime.of(2027, 1, 15, 13, 0))
                .totalPriceKrw(41_400L).monthlyCredits(7_000L).termMonths(6).periodCount(6)
                .refundPerPeriodKrw(6_900L).policyVersion("v1").build();
        SubscriptionPeriod period = SubscriptionPeriod.builder()
                .subscriptionPeriodId(periodId).subscriptionId(subscriptionId).userId(userId).periodIndex(1)
                .periodStartAt(LocalDateTime.of(2026, 7, 15, 13, 0))
                .periodEndAt(LocalDateTime.of(2026, 8, 15, 13, 0))
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(6_900L).build();

        given(transactions.findByIdempotencyKeyForUpdate("purchase-1"))
                .willReturn(Optional.empty(), Optional.empty());
        given(transactions.save(any(PaymentTransaction.class))).willReturn(transaction);
        given(paymentPort.initialize(transaction.getPaymentTransactionId(), 41_400L)).willReturn("manual:purchase-1");
        given(paymentPort.status("manual:purchase-1"))
                .willReturn(new PaymentSnapshot(PaymentStatus.PAID, 41_400L, "KRW"));
        given(activationService.activate(userId, ProductCode.PRO_SIX_MONTH))
                .willReturn(new SubscriptionActivationResult(subscription, List.of(period)));

        AccountLifecycleFence lifecycleFence = mock(AccountLifecycleFence.class);
        ManualSubscriptionPurchaseService service = service(
                transactions, paymentPort, manualPaymentAdapter, activationService, ledger, lifecycleFence);

        SubscriptionPurchaseResponse response = service.purchase(userId, ProductCode.PRO_SIX_MONTH, "purchase-1");

        assertThat(response.status()).isEqualTo(PaymentTransactionStatus.PAID);
        assertThat(response.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(response.grantedCredits()).isEqualTo(7_000L);
        assertThat(transaction.getPaymentOrigin()).isEqualTo(PaymentOrigin.MANUAL_TEST);
        assertThat(transaction.getCurrency()).isEqualTo("KRW");
        assertThat(transaction.getStatusChangedAt()).isEqualTo(LocalDateTime.of(2026, 7, 15, 13, 0));
        verify(manualPaymentAdapter).markPaid("manual:purchase-1");
        verify(ledger).grantPlan(userId, subscriptionId, 1, periodId, 7_000L,
                period.getPeriodEndAt(), response != null ? anyLocalDateTime() : null);
        var lockOrder = inOrder(lifecycleFence, transactions);
        lockOrder.verify(lifecycleFence).lockActive(userId);
        lockOrder.verify(transactions).lockIdempotencyKey("purchase-1");
        assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
    }

    @Test
    void purchase_shouldReturnExistingPaidTransactionForRetry() {
        UUID userId = UUID.randomUUID();
        PaymentTransaction existing = newTransaction(userId, ProductCode.PRO_MONTHLY, "purchase-2", 13_800L);
        UUID subscriptionId = UUID.randomUUID();
        existing.markPaid(subscriptionId, LocalDateTime.of(2026, 7, 15, 13, 0));
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        given(transactions.findByIdempotencyKeyForUpdate("purchase-2"))
                .willReturn(Optional.of(existing), Optional.of(existing));

        ManualSubscriptionPurchaseService service = service(
                transactions,
                mock(PaymentPort.class),
                mock(ManualPaymentAdapter.class),
                mock(LocalSubscriptionActivationService.class),
                mock(CreditLedgerService.class),
                mock(AccountLifecycleFence.class));

        SubscriptionPurchaseResponse response = service.purchase(userId, ProductCode.PRO_MONTHLY, "purchase-2");

        assertThat(response.status()).isEqualTo(PaymentTransactionStatus.PAID);
        assertThat(response.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(response.grantedCredits()).isEqualTo(7_000L);
    }

    @Test
    void purchase_shouldFailClosedWhenBillingSwitchIsOff() {
        ManualSubscriptionPurchaseService service = new ManualSubscriptionPurchaseService(
                new BillingProperties(false, "manual"), new CreditPolicyCatalogV1(),
                mock(PaymentTransactionRepository.class), mock(PaymentPort.class), mock(ManualPaymentAdapter.class),
                mock(LocalSubscriptionActivationService.class), mock(CreditLedgerService.class),
                Clock.system(ZoneId.of("Asia/Seoul")),
                mock(com.java.bukae.user.service.account.AccountLifecycleFence.class));

        assertThatThrownBy(() -> service.purchase(UUID.randomUUID(), ProductCode.PRO_MONTHLY, "purchase-3"))
                .isInstanceOf(BusinessException.class);
    }

    private ManualSubscriptionPurchaseService service(
            PaymentTransactionRepository transactions,
            PaymentPort paymentPort,
            ManualPaymentAdapter manualPaymentAdapter,
            LocalSubscriptionActivationService activationService,
            CreditLedgerService ledger,
            AccountLifecycleFence lifecycleFence) {
        return new ManualSubscriptionPurchaseService(
                new BillingProperties(true, "manual"), new CreditPolicyCatalogV1(), transactions,
                paymentPort, manualPaymentAdapter, activationService, ledger,
                Clock.fixed(Instant.parse("2026-07-15T04:00:00Z"), ZoneId.of("Asia/Seoul")),
                lifecycleFence);
    }

    private PaymentTransaction newTransaction(UUID userId, ProductCode productCode, String key, long amount) {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(userId)
                .productCode(BillingProductCode.valueOf(productCode.name()))
                .status(PaymentTransactionStatus.CREATED).paymentOrigin(PaymentOrigin.MANUAL_TEST)
                .amountKrw(amount).currency("KRW").idempotencyKey(key)
                .statusChangedAt(LocalDateTime.of(2026, 7, 15, 13, 0)).build();
    }

    private LocalDateTime anyLocalDateTime() {
        return LocalDateTime.of(2026, 7, 15, 13, 0);
    }
}
