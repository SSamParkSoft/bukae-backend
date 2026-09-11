package com.java.bukae.user.service.credit;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.credit.CreditAccountResponse;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.purchase.TopUpEligibilityService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class CreditAccountQueryServiceTest {

    private static SpendableCreditPoolService spendablePool(List<CreditBucket> buckets) {
        SpendableCreditPoolService pool = mock(SpendableCreditPoolService.class);
        given(pool.read(any(), any())).willReturn(buckets);
        return pool;
    }

    @Test
    void accountExcludesExpiredAvailableButRetainsReservedAndRefundHeldTotals() {
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        TopUpEligibilityService eligibility = mock(TopUpEligibilityService.class);
        BillingRenewalAttemptRepository renewals = mock(BillingRenewalAttemptRepository.class);
        LocalDateTime now = LocalDateTime.of(2026, 6, 24, 12, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        UUID userId = UUID.randomUUID();
        CreditBucket expired = CreditBucket.builder().bucketId(UUID.randomUUID()).userId(userId)
                .bucketType(CreditBucketType.TOP_UP).grantKey("topup:expired").grantedAmount(7_000L)
                .availableAmount(6_400L).reservedAmount(600L).grantedAt(now.minusMonths(1)).expiresAt(now).build();
        CreditBucket held = CreditBucket.builder().bucketId(UUID.randomUUID()).userId(userId)
                .bucketType(CreditBucketType.PRO_PLAN).grantKey("plan:held").grantedAmount(7_000L)
                .availableAmount(0L).refundHeldAmount(7_000L).grantedAt(now.minusDays(1)).expiresAt(now.plusMonths(1)).build();
        CreditBucket beta = CreditBucket.builder().bucketId(UUID.randomUUID()).userId(userId)
                .bucketType(CreditBucketType.BETA).grantKey("beta:remaining").grantedAmount(1_000L)
                .availableAmount(500L).grantedAt(now.minusMonths(2)).build();
        given(buckets.findByUserId(userId)).willReturn(List.of(expired, held, beta));
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(Optional.empty());
        CreditAccountQueryService service = new CreditAccountQueryService(wallets, buckets, subscriptions, periods,
                new CreditPolicyCatalogV1(), new BillingProperties(false, "disabled"), eligibility, renewals,
                clock, spendablePool(List.of(beta)));

        CreditAccountResponse response = service.getAccount(userId);

        assertThat(response.balance()).isEqualTo(500L);
        assertThat(response.bucketTotals().topUp().available()).isZero();
        assertThat(response.bucketTotals().topUp().reserved()).isEqualTo(600L);
        assertThat(response.bucketTotals().proPlan().refundHeld()).isEqualTo(7_000L);
        assertThat(response.bucketTotals().beta().available()).isEqualTo(500L);
        verify(wallets, never()).findById(userId);
    }

    @Test
    void account_shouldProjectSubscriptionCatalogEligibilityAndBucketTotals() {
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        TopUpEligibilityService topUpEligibility = mock(TopUpEligibilityService.class);
        BillingRenewalAttemptRepository renewalAttempts = mock(BillingRenewalAttemptRepository.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 12, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();

        Subscription subscription = Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_SIX_MONTH)
                .status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(now.minusMonths(1)).serviceEndAt(now.plusMonths(5))
                .totalPriceKrw(41_400L).monthlyCredits(7_000L).termMonths(6).periodCount(6)
                .refundPerPeriodKrw(6_900L).policyVersion("v1").build();
        SubscriptionPeriod period = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(subscriptionId).userId(userId)
                .periodIndex(2).periodStartAt(now.minusDays(1)).periodEndAt(now.plusMonths(1))
                .status(SubscriptionPeriodStatus.GRANTED).creditAmount(7_000L).refundAmountKrw(6_900L).build();
        CreditBucket plan = CreditBucket.builder()
                .bucketId(UUID.randomUUID()).userId(userId).bucketType(CreditBucketType.PRO_PLAN)
                .grantKey("plan:test").grantedAmount(7_000L).availableAmount(6_000L).reservedAmount(1_000L)
                .grantedAt(now.minusDays(1)).expiresAt(now.plusMonths(3)).build();
        CreditBucket beta = CreditBucket.builder()
                .bucketId(UUID.randomUUID()).userId(userId).bucketType(CreditBucketType.BETA)
                .grantKey("beta:test").grantedAmount(3_000L).availableAmount(2_000L).reservedAmount(0L)
                .grantedAt(now.minusMonths(1)).build();
        UserCredit wallet = mock(UserCredit.class);

        given(wallet.getBalance()).willReturn(9_000L);
        given(wallets.findById(userId)).willReturn(Optional.of(wallet));
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(Optional.of(subscription));
        given(periods.findBySubscriptionIdOrderByPeriodIndex(subscriptionId)).willReturn(List.of(period));
        given(buckets.findByUserId(userId)).willReturn(List.of(beta, plan));
        given(topUpEligibility.isEligible(subscription, userId, now)).willReturn(true);

        CreditAccountQueryService service = new CreditAccountQueryService(
                wallets, buckets, subscriptions, periods, new CreditPolicyCatalogV1(),
                new BillingProperties(true, "manual"), topUpEligibility, renewalAttempts, clock, spendablePool(List.of(beta, plan)));

        CreditAccountResponse response = service.getAccount(userId);

        assertThat(response.balance()).isEqualTo(8_000L);
        assertThat(response.planName()).isEqualTo("pro");
        assertThat(response.topUpEligibility().reason())
                .isEqualTo(CreditAccountResponse.TopUpEligibilityReason.ELIGIBLE);
        assertThat(response.currentSubscription().currentPeriod().periodIndex()).isEqualTo(2);
        assertThat(response.currentSubscription().termMonths()).isEqualTo(6);
        assertThat(response.currentSubscription().cancellationScheduled()).isTrue();
        assertThat(response.catalog().proMonthly().creditValidity()).isEqualTo(Period.ofMonths(1));
        assertThat(response.catalog().topUp().creditValidity()).isEqualTo(Period.ofMonths(1));
        assertThat(response.catalog().proMonthly().priceKrw()).isEqualTo(15_900L);
        assertThat(response.catalog().proMonthly().refundPerPeriodKrw()).isEqualTo(15_900L);
        assertThat(response.catalog().proSixMonth().priceKrw()).isEqualTo(59_400L);
        assertThat(response.catalog().proSixMonth().refundPerPeriodKrw()).isEqualTo(9_900L);
        assertThat(response.bucketTotals().proPlan().available()).isEqualTo(6_000L);
        assertThat(response.bucketTotals().proPlan().reserved()).isEqualTo(1_000L);
        assertThat(response.nearestExpiry()).isEqualTo(now.plusMonths(3));
    }

    @Test
    void account_withoutCurrentSubscription_shouldUseBetaAndExplainDisabledPurchase() {
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        TopUpEligibilityService topUpEligibility = mock(TopUpEligibilityService.class);
        BillingRenewalAttemptRepository renewalAttempts = mock(BillingRenewalAttemptRepository.class);
        Clock clock = Clock.fixed(java.time.Instant.parse("2026-07-14T03:00:00Z"), ApplicationClockConfig.SEOUL_ZONE);
        UUID userId = UUID.randomUUID();
        given(wallets.findById(userId)).willReturn(Optional.empty());
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(Optional.empty());
        given(buckets.findByUserId(userId)).willReturn(List.of());

        CreditAccountResponse response = new CreditAccountQueryService(
                wallets, buckets, subscriptions, periods, new CreditPolicyCatalogV1(),
                new BillingProperties(false, "disabled"), topUpEligibility, renewalAttempts, clock, spendablePool(List.of())).getAccount(userId);

        assertThat(response.balance()).isZero();
        assertThat(response.planName()).isEqualTo("beta");
        assertThat(response.currentSubscription()).isNull();
        assertThat(response.topUpEligibility().reason())
                .isEqualTo(CreditAccountResponse.TopUpEligibilityReason.PURCHASE_DISABLED);
    }

    @Test
    void temporaryRenewalGrace_keepsProDisplayButBlocksTopUp() {
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        TopUpEligibilityService topUpEligibility = mock(TopUpEligibilityService.class);
        BillingRenewalAttemptRepository renewalAttempts = mock(BillingRenewalAttemptRepository.class);
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 24, 12, 0);
        Subscription expired = Subscription.builder().subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(now.minusMonths(1)).serviceEndAt(now.minusMinutes(1))
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1").build();
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        given(wallets.findById(userId)).willReturn(Optional.empty());
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(Optional.of(expired));
        given(renewalAttempts.existsGraceRenewalBySourceSubscriptionId(subscriptionId)).willReturn(true);
        given(buckets.findByUserId(userId)).willReturn(List.of());
        given(topUpEligibility.isEligible(expired, userId, now)).willReturn(false);

        CreditAccountResponse response = new CreditAccountQueryService(
                wallets, buckets, subscriptions, periods, new CreditPolicyCatalogV1(),
                new BillingProperties(true, "manual"), topUpEligibility, renewalAttempts, clock, spendablePool(List.of())).getAccount(userId);

        assertThat(response.planName()).isEqualTo("pro");
        assertThat(response.topUpEligibility().eligible()).isFalse();
    }

    @Test
    void finalD1Failure_doesNotKeepExpiredSourceInGrace() {
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        TopUpEligibilityService topUpEligibility = mock(TopUpEligibilityService.class);
        BillingRenewalAttemptRepository renewalAttempts = mock(BillingRenewalAttemptRepository.class);
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 25, 12, 0);
        Subscription expired = Subscription.builder().subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(now.minusMonths(1)).serviceEndAt(now.minusDays(1))
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1").build();
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        given(wallets.findById(userId)).willReturn(Optional.empty());
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(Optional.of(expired));
        given(renewalAttempts.existsGraceRenewalBySourceSubscriptionId(subscriptionId)).willReturn(false);
        given(buckets.findByUserId(userId)).willReturn(List.of());

        CreditAccountResponse response = new CreditAccountQueryService(
                wallets, buckets, subscriptions, periods, new CreditPolicyCatalogV1(),
                new BillingProperties(true, "manual"), topUpEligibility, renewalAttempts, clock, spendablePool(List.of())).getAccount(userId);

        assertThat(response.planName()).isEqualTo("beta");
        assertThat(response.currentSubscription()).isNull();
    }
}
