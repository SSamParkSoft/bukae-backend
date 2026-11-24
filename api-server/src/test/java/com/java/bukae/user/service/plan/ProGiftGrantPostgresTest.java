package com.java.bukae.user.service.plan;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.plan.ProGiftGrantRequest;
import com.java.bukae.user.dto.plan.ProGiftGrantResponse;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class, ProGiftGrantService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 20, unit = TimeUnit.SECONDS)
class ProGiftGrantPostgresTest {
    private static final Instant NOW = Instant.parse("2026-01-31T04:05:06.123456789Z");
    private static final LocalDateTime PAID_UNTIL = LocalDateTime.parse("2026-02-12T11:00:00");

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
    @Autowired ProGiftGrantRepository gifts;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired PaymentTransactionRepository payments;
    @Autowired ProGiftGrantService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean Clock applicationClock;

    private User actor;

    @BeforeEach
    void setUp() {
        given(applicationClock.instant()).willReturn(NOW);
        actor = createUser(Role.ADMIN);
    }

    @Test
    void concurrentDistinctRequestsAppendToPaidTermWithoutChangingPaymentLedger() throws Exception {
        User recipient = createUser(Role.USER);
        UUID subscriptionId = createCancelledSubscription(recipient.getId(), PAID_UNTIL);
        List<String> originalLedger = paymentLedger(recipient.getId());

        List<ProGiftGrantResponse> gifts = race(
                () -> service.grant(actor.getId(), requestFor(recipient)),
                () -> service.grant(actor.getId(), requestFor(recipient)))
                .stream().sorted(Comparator.comparing(ProGiftGrantResponse::startsAt)).toList();

        assertThat(gifts.getFirst().startsAt()).isEqualTo(PAID_UNTIL.atZone(SEOUL_ZONE).toOffsetDateTime());
        assertThat(gifts.getFirst().endsAt()).isEqualTo(gifts.getFirst().startsAt().plusMonths(1));
        assertThat(gifts.getLast().startsAt()).isEqualTo(gifts.getFirst().endsAt());
        assertThat(gifts.getLast().endsAt()).isEqualTo(gifts.getLast().startsAt().plusMonths(1));
        assertThat(giftCount(recipient.getId())).isEqualTo(2);
        Subscription paid = subscriptions.findById(subscriptionId).orElseThrow();
        assertThat(paid.getStatus()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(paid.getServiceEndAt()).isEqualTo(PAID_UNTIL);
        assertThat(paid.effectiveServiceEndAt()).isEqualTo(gifts.getLast().endsAt().toLocalDateTime());
        assertThat(paymentLedger(recipient.getId())).containsExactlyElementsOf(originalLedger);
    }

    @Test
    void overdueCancellationEndsAtOriginalCutoffAndGiftStartsNow() {
        User recipient = createUser(Role.USER);
        LocalDateTime paidUntil = PAID_UNTIL.minusMonths(1);
        UUID subscriptionId = createCancelledSubscription(recipient.getId(), paidUntil);
        List<String> originalLedger = paymentLedger(recipient.getId());

        ProGiftGrantResponse gift = service.grant(actor.getId(), requestFor(recipient));

        assertThat(gift.startsAt()).isEqualTo(OffsetDateTime.parse("2026-01-31T13:05:06.123456+09:00"));
        Subscription ended = subscriptions.findById(subscriptionId).orElseThrow();
        assertThat(ended.getStatus()).isEqualTo(SubscriptionStatus.ENDED);
        assertThat(ended.getEndedAt()).isEqualTo(paidUntil);
        assertThat(ended.getServiceEndAt()).isEqualTo(paidUntil);
        assertThat(ended.effectiveServiceEndAt()).isEqualTo(paidUntil);
        assertThat(paymentLedger(recipient.getId())).containsExactlyElementsOf(originalLedger);
    }

    @Test
    void expiredGiftDoesNotOpenCheckoutUntilCancelledContractHasEnded() {
        User target = createUser(Role.USER);
        UUID subscriptionId = createCancelledSubscription(target.getId(), PAID_UNTIL);
        var grant = service.grant(actor.getId(), requestFor(target));
        LocalDateTime cutoff = grant.endsAt().toLocalDateTime();
        assertThat(gifts.findActive(target.getId(), cutoff)).isEmpty();
        assertThat(gifts.blocksNewPurchase(target.getId(), cutoff)).isTrue();

        Subscription subscription = subscriptions.findById(subscriptionId).orElseThrow();
        subscription.end(cutoff);
        subscriptions.saveAndFlush(subscription);
        assertThat(gifts.blocksNewPurchase(target.getId(), cutoff)).isFalse();
    }

    @Test
    void concurrentExactReplayPersistsOneGiftAndReturnsTheSameCalendarMonth() throws Exception {
        User recipient = createUser(Role.USER);
        ProGiftGrantRequest request = requestFor(recipient);

        List<ProGiftGrantResponse> gifts = race(() -> service.grant(actor.getId(), request),
                () -> service.grant(actor.getId(), request));

        assertThat(gifts.getFirst()).isEqualTo(gifts.getLast());
        assertThat(gifts.getFirst().startsAt()).isEqualTo(OffsetDateTime.parse("2026-01-31T13:05:06.123456+09:00"));
        assertThat(gifts.getFirst().endsAt()).isEqualTo(OffsetDateTime.parse("2026-02-28T13:05:06.123456+09:00"));
        assertThat(giftCount(recipient.getId())).isEqualTo(1);
        assertThat(paymentLedger(recipient.getId())).isEmpty();
        assertThatThrownBy(() -> service.grant(createUser(Role.ADMIN).getId(), request))
                .isInstanceOfSatisfying(BusinessException.class, failure ->
                        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.PRO_GIFT_REQUEST_ID_REUSED));
    }

    @Test
    void sameRequestIdForDifferentRecipientsHasOneSuccessAndOneConflict() throws Exception {
        User first = createUser(Role.USER);
        User second = createUser(Role.USER);
        UUID requestId = UUID.randomUUID();

        List<String> results = race(() -> grantResult(first, requestId), () -> grantResult(second, requestId));

        assertThat(results).containsExactlyInAnyOrder("200", ErrorCode.PRO_GIFT_REQUEST_ID_REUSED.getCode());
        assertThat(giftCount(first.getId()) + giftCount(second.getId())).isEqualTo(1);
    }

    private String grantResult(User recipient, UUID requestId) {
        try {
            service.grant(actor.getId(), new ProGiftGrantRequest(recipient.getEmail(), requestId));
            return "200";
        } catch (BusinessException exception) {
            return exception.getErrorCode().getCode();
        }
    }

    private static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> action : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return action.call();
                }));
            }
            return List.of(futures.getFirst().get(10, TimeUnit.SECONDS), futures.getLast().get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static ProGiftGrantRequest requestFor(User user) {
        return new ProGiftGrantRequest(user.getEmail(), UUID.randomUUID());
    }

    private User createUser(Role role) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.test").name("Gift Test")
                .provider("test").providerId(UUID.randomUUID().toString()).roles(Set.of(role)).build());
    }

    private UUID createCancelledSubscription(UUID userId, LocalDateTime paidUntil) {
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime paidAt = paidUntil.minusMonths(1);
        subscriptions.saveAndFlush(Subscription.builder().subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(paidAt).serviceEndAt(paidUntil).totalPriceKrw(15_900L).termMonths(1)
                .policyVersion("unlimited-v1").cancelRequestedAt(paidAt.plusDays(1)).build());
        payments.saveAndFlush(PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID()).userId(userId)
                .productCode(BillingProductCode.PRO_MONTHLY).paymentOrigin(PaymentOrigin.PG)
                .status(PaymentTransactionStatus.PAID).amountKrw(15_900L).currency("KRW")
                .idempotencyKey("payment-" + subscriptionId).providerOrderId("order-" + subscriptionId)
                .subscriptionId(subscriptionId).paymentReference("key-" + subscriptionId)
                .paidAt(paidAt).statusChangedAt(paidAt).build());
        return subscriptionId;
    }

    private int giftCount(UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM pro_gift_grants WHERE user_id = ?", Integer.class, userId);
    }

    private List<String> paymentLedger(UUID userId) {
        return jdbc.queryForList("SELECT to_jsonb(p)::text FROM payment_transactions p WHERE user_id = ?", String.class, userId);
    }
}
