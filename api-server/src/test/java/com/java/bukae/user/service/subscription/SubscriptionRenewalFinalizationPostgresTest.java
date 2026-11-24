package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.scheduler.SubscriptionRenewalScheduler;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, SubscriptionEndingItemService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SubscriptionRenewalFinalizationPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired UserRepository users;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired BillingPaymentMethodRepository methods;
    @Autowired BillingRenewalAttemptRepository attempts;
    @Autowired PaymentTransactionRepository payments;
    @Autowired SubscriptionEndingItemService endingItemService;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void finalizationOrderEndsAndFlushesSourceBeforeInsertingActiveReplacement() {
        LocalDateTime dueAt = LocalDateTime.of(2026, 8, 24, 16, 27, 16);
        User user = users.saveAndFlush(User.builder().email("renewal-" + UUID.randomUUID() + "@test.local")
                .name("renewal").provider("test").providerId(UUID.randomUUID().toString()).build());
        UUID sourceId = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> subscriptions.saveAndFlush(subscription(
                sourceId, user.getId(), SubscriptionStatus.ACTIVE, dueAt.minusMonths(1), dueAt)));

        UUID replacementId = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Subscription source = subscriptions.findByIdForUpdate(sourceId).orElseThrow();
            source.end(dueAt);
            subscriptions.flush(); // releases uk_subscriptions_user_active before the replacement insert
            subscriptions.saveAndFlush(subscription(replacementId, user.getId(), SubscriptionStatus.ACTIVE,
                    dueAt, dueAt.plusMonths(1)));
        });

        assertThat(subscriptions.findById(sourceId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.ENDED);
        assertThat(subscriptions.findById(replacementId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void renewalChargesOnceAtGiftEndAndStartsTheReplacementPaidTermThere() {
        LocalDateTime paidEnd = LocalDateTime.of(2026, 8, 24, 16, 27, 16);
        LocalDateTime giftEnd = paidEnd.plusDays(30);
        User user = createUser();
        UUID sourceId = UUID.randomUUID();
        Subscription source = subscription(sourceId, user.getId(), SubscriptionStatus.ACTIVE,
                paidEnd.minusMonths(1), paidEnd);
        source.deferRenewalUntil(giftEnd);
        subscriptions.saveAndFlush(source);
        methods.saveAndFlush(BillingPaymentMethod.builder().paymentMethodId(UUID.randomUUID()).userId(user.getId())
                .provider("TOSS").customerKey("customer").billingKeyCiphertext("v1:cipher")
                .encryptionKeyVersion(1).status("ACTIVE").active(true).registeredAt(paidEnd.minusDays(1)).build());
        assertThat(subscriptions.findDueRenewalCandidates(giftEnd.minusSeconds(1), 100))
                .extracting(SubscriptionRepository.RenewalCandidate::getSubscriptionId).doesNotContain(sourceId);

        TossPaymentsClient toss = mock(TossPaymentsClient.class);
        when(toss.chargeBilling(eq("billing-key"), eq("customer"), anyString(), anyString(), eq(15_900L)))
                .thenAnswer(invocation -> new TossPaymentResponse("payment-key", invocation.getArgument(2),
                        "DONE", 15_900L, "KRW", giftEnd.toString(), null));
        BillingKeyCipher cipher = mock(BillingKeyCipher.class);
        when(cipher.decrypt("v1:cipher")).thenReturn("billing-key");
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        Clock clock = Clock.fixed(giftEnd.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionRenewalFinalizationService finalization = new SubscriptionRenewalFinalizationService(
                subscriptions, attempts, methods, payments, fence, clock, transactionManager);
        SubscriptionRenewalService renewal = new SubscriptionRenewalService(subscriptions, attempts, methods,
                payments, toss, cipher, fence, new BillingProperties(true, "toss"), clock, transactionManager,
                finalization, mock(BillingNotificationService.class));

        assertThat(renewal.runOnce()).isEqualTo(1);
        assertThat(renewal.runOnce()).isZero();

        Subscription ended = subscriptions.findById(sourceId).orElseThrow();
        Subscription replacement = subscriptions.findTopByUserIdOrderByServiceEndAtDesc(user.getId()).orElseThrow();
        assertThat(ended.getServiceEndAt()).isEqualTo(paidEnd);
        assertThat(ended.getEndedAt()).isEqualTo(giftEnd);
        assertThat(replacement.getServiceStartAt()).isEqualTo(giftEnd);
        assertThat(replacement.getServiceEndAt()).isEqualTo(giftEnd.plusMonths(1));
        assertThat(attempts.findByLogicalRenewalKeyAndAttemptNumber("renewal:v1:" + sourceId + ":"
                + giftEnd + ":PRO_MONTHLY", 0)).get().satisfies(attempt -> {
                    assertThat(attempt.getOriginalDueAt()).isEqualTo(giftEnd);
                    assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.SUCCEEDED);
                });
        verify(toss).chargeBilling(eq("billing-key"), eq("customer"), anyString(), anyString(), eq(15_900L));
        verifyNoMoreInteractions(toss);
    }

    @Test
    void schedulerFinalizesGiftCancellationAtItsKeysetBoundary() {
        LocalDateTime paidEnd = LocalDateTime.of(2026, 10, 1, 0, 0);
        LocalDateTime giftEnd = paidEnd.plusDays(30);
        UUID subscriptionId = UUID.randomUUID();
        Subscription source = subscription(subscriptionId, createUser().getId(), SubscriptionStatus.CANCEL_SCHEDULED,
                paidEnd.minusMonths(1), paidEnd);
        source.deferRenewalUntil(giftEnd);
        subscriptions.saveAndFlush(source);
        UUID legacyId = UUID.randomUUID();
        subscriptions.saveAndFlush(subscription(legacyId, createUser().getId(), SubscriptionStatus.CANCEL_SCHEDULED,
                paidEnd.minusMonths(1), paidEnd));

        UUID startId = new UUID(0L, 0L);
        assertThat(subscriptions.findGiftEndingCandidatesAfter(giftEnd.minusSeconds(1), paidEnd, startId, 100))
                .extracting(SubscriptionRepository.EndingCandidate::getSubscriptionId).doesNotContain(subscriptionId);
        assertThat(subscriptions.findGiftEndingCandidatesAfter(giftEnd, paidEnd.plusDays(1), startId, 100))
                .filteredOn(candidate -> candidate.getSubscriptionId().equals(subscriptionId)).singleElement()
                .extracting(SubscriptionRepository.EndingCandidate::getEffectiveServiceEndAt).isEqualTo(giftEnd);
        assertThat(subscriptions.findGiftEndingCandidatesAfter(giftEnd, giftEnd, subscriptionId, 100))
                .extracting(SubscriptionRepository.EndingCandidate::getSubscriptionId).doesNotContain(subscriptionId);

        runEndingSchedulerAt(giftEnd.minusSeconds(1));
        assertThat(subscriptions.findById(subscriptionId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);

        runEndingSchedulerAt(giftEnd.plusSeconds(1));
        runEndingSchedulerAt(giftEnd.plusSeconds(2));
        assertThat(subscriptions.findById(subscriptionId)).get().satisfies(ended -> {
            assertThat(ended.getStatus()).isEqualTo(SubscriptionStatus.ENDED);
            assertThat(ended.getEndedAt()).isEqualTo(giftEnd);
            assertThat(ended.getServiceEndAt()).isEqualTo(paidEnd);
        });
        assertThat(subscriptions.findById(legacyId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
    }

    private void runEndingSchedulerAt(LocalDateTime at) {
        Clock clock = Clock.fixed(at.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionEndingService ending = new SubscriptionEndingService(subscriptions, endingItemService, clock);
        new SubscriptionRenewalScheduler(mock(SubscriptionRenewalService.class), ending).run();
    }

    private User createUser() {
        return users.saveAndFlush(User.builder().email("renewal-" + UUID.randomUUID() + "@test.local")
                .name("renewal").provider("test").providerId(UUID.randomUUID().toString()).build());
    }

    private static Subscription subscription(UUID id, UUID userId, SubscriptionStatus status,
                                             LocalDateTime start, LocalDateTime end) {
        return Subscription.builder().subscriptionId(id).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(status).serviceStartAt(start).serviceEndAt(end).totalPriceKrw(15_900L)
                .termMonths(1).policyVersion("unlimited-v1").build();
    }
}
