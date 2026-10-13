package com.java.bukae.project.admission;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicAdmissionCoordinatorTest {
    final UUID user = UUID.randomUUID();
    final AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
    final Manager manager = new Manager();
    final PublicAdmissionCoordinator coordinator = new PublicAdmissionCoordinator(
            new ObjectMapper(), manager, fence, Duration.ofMillis(100), Duration.ofMillis(200), Duration.ofMillis(5));

    @Test void identicalFollowersWaitUntilCommitAndCompletedResultsAreNotCached() throws Exception {
        when(fence.tryLock(user)).thenReturn(true);
        CountDownLatch admitted = new CountDownLatch(1), commit = new CountDownLatch(1);
        manager.commitWait = commit;
        AtomicInteger writes = new AtomicInteger();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var owner = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> {
                writes.incrementAndGet(); admitted.countDown(); return "result";
            }));
            assertThat(admitted.await(1, TimeUnit.SECONDS)).isTrue();
            var follower = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> "wrong"));
            Thread.sleep(30);
            assertThat(follower.isDone()).isFalse();
            assertThat(manager.begins.get()).isEqualTo(1);
            commit.countDown();
            assertThat(owner.get(1, TimeUnit.SECONDS)).isEqualTo("result");
            assertThat(follower.get(1, TimeUnit.SECONDS)).isEqualTo("result");
            assertThat(writes.get()).isEqualTo(1);
            assertThat(coordinator.admit(user, "reference", "key", "body", () -> "replay")).isEqualTo("replay");
            assertThat(manager.begins.get()).isEqualTo(2);
        }
    }

    @Test void followerCancellationDoesNotRemoveOrCancelWinner() throws Exception {
        when(fence.tryLock(user)).thenReturn(true);
        CountDownLatch admitted = new CountDownLatch(1), commit = new CountDownLatch(1);
        manager.commitWait = commit;
        try (var executor = Executors.newFixedThreadPool(3)) {
            var owner = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> {
                admitted.countDown(); return "result";
            }));
            assertThat(admitted.await(1, TimeUnit.SECONDS)).isTrue();
            var cancelled = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> "wrong"));
            Thread.sleep(25);
            cancelled.cancel(true);
            var follower = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> "wrong"));
            Thread.sleep(25);
            assertThat(manager.begins.get()).isEqualTo(1);
            commit.countDown();
            assertThat(owner.get(1, TimeUnit.SECONDS)).isEqualTo("result");
            assertThat(follower.get(1, TimeUnit.SECONDS)).isEqualTo("result");
        }
    }

    @Test void followerTimeoutLeavesWinnerAvailableToLaterFollower() throws Exception {
        when(fence.tryLock(user)).thenReturn(true);
        CountDownLatch admitted = new CountDownLatch(1), commit = new CountDownLatch(1);
        manager.commitWait = commit;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var owner = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> {
                admitted.countDown(); return "result";
            }));
            assertThat(admitted.await(1, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> coordinator.admit(user, "reference", "key", "body", () -> "wrong"))
                    .isInstanceOf(PublicAdmissionBusyException.class);
            assertThat(manager.begins.get()).isEqualTo(1);
            var follower = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> "wrong"));
            Thread.sleep(25);
            commit.countDown();
            assertThat(owner.get(1, TimeUnit.SECONDS)).isEqualTo("result");
            assertThat(follower.get(1, TimeUnit.SECONDS)).isEqualTo("result");
            assertThat(manager.begins.get()).isEqualTo(1);
        }
    }

    @Test void ownerBodyOperationAndRawKeyAreIndependent() throws Exception {
        when(fence.tryLock(any())).thenReturn(true);
        CountDownLatch commits = new CountDownLatch(1), admitted = new CountDownLatch(5);
        manager.commitWait = commits;
        try (var executor = Executors.newFixedThreadPool(5)) {
            var jobs = java.util.List.of(
                    executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> { admitted.countDown(); return 1; })),
                    executor.submit(() -> coordinator.admit(UUID.randomUUID(), "reference", "key", "body", () -> { admitted.countDown(); return 2; })),
                    executor.submit(() -> coordinator.admit(user, "ideation", "key", "body", () -> { admitted.countDown(); return 3; })),
                    executor.submit(() -> coordinator.admit(user, "reference", "key", "changed", () -> { admitted.countDown(); return 4; })),
                    executor.submit(() -> coordinator.admit(user, "reference", " key", "body", () -> { admitted.countDown(); return 5; })));
            assertThat(admitted.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(manager.begins.get()).isEqualTo(5);
            commits.countDown();
            for (int index = 0; index < jobs.size(); index++) assertThat(jobs.get(index).get(1, TimeUnit.SECONDS)).isEqualTo(index + 1);
        }
    }

    @Test void requestHashCoversAllFieldsAndPreservesCategoryOrderEvenWithNonEmptyHttpMapper() throws Exception {
        when(fence.tryLock(any())).thenReturn(true);
        var configuredMapper = new ObjectMapper().setSerializationInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY);
        var configured = new PublicAdmissionCoordinator(configuredMapper, manager, fence,
                Duration.ofMillis(100), Duration.ofSeconds(1), Duration.ofMillis(5));
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var bodies = java.util.List.of(
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("url", "title", java.util.List.of(first, second), "memo"),
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("changed", "title", java.util.List.of(first, second), "memo"),
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("url", "changed", java.util.List.of(first, second), "memo"),
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("url", "title", java.util.List.of(second, first), "memo"),
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("url", "title", java.util.List.of(first, second), "changed"),
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("url", "title", null, null),
                new com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest("url", "title", java.util.List.of(), ""));
        CountDownLatch commits = new CountDownLatch(1), admitted = new CountDownLatch(bodies.size());
        manager.commitWait = commits;
        try (var executor = Executors.newFixedThreadPool(bodies.size())) {
            var jobs = bodies.stream().map(body -> executor.submit(() -> configured.admit(user, "reference", "key", body,
                    () -> { admitted.countDown(); return body; }))).toList();
            try {
                assertThat(admitted.await(1, TimeUnit.SECONDS)).isTrue();
                assertThat(manager.begins.get()).isEqualTo(bodies.size());
            } finally { commits.countDown(); }
            for (int index = 0; index < jobs.size(); index++) assertThat(jobs.get(index).get(1, TimeUnit.SECONDS)).isEqualTo(bodies.get(index));
        }
    }

    @Test void followerReceivesCommitFailureAndCanRetryAfterOwnerCompletes() throws Exception {
        when(fence.tryLock(user)).thenReturn(true);
        CountDownLatch admitted = new CountDownLatch(1), commit = new CountDownLatch(1);
        manager.commitWait = commit;
        manager.commitFailure = new IllegalStateException("commit failed");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var owner = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> {
                admitted.countDown(); return "uncommitted";
            }));
            assertThat(admitted.await(1, TimeUnit.SECONDS)).isTrue();
            var follower = executor.submit(() -> coordinator.admit(user, "reference", "key", "body", () -> "wrong"));
            Thread.sleep(25);
            commit.countDown();
            assertThatThrownBy(() -> owner.get(1, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> follower.get(1, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(manager.begins.get()).isEqualTo(1);
            manager.commitFailure = null;
            assertThat(coordinator.admit(user, "reference", "key", "body", () -> "retry")).isEqualTo("retry");
        }
    }

    @Test void retriesOnlyConfirmedBusyWithRollbackBeforeNextAttempt() {
        when(fence.tryLock(user)).thenReturn(false, false, true);
        assertThat(coordinator.admit(user, "reference", "key", "body", () -> "result")).isEqualTo("result");
        assertThat(manager.rollbacks.get()).isEqualTo(2);
        assertThat(manager.begins.get()).isEqualTo(3);
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    @Test void doesNotRetryServiceOrCommitFailures() {
        when(fence.tryLock(user)).thenReturn(true);
        assertThatThrownBy(() -> coordinator.admit(user, "reference", "key", "body", () -> {
            throw new IllegalStateException("write failed");
        })).hasMessage("write failed");
        assertThat(manager.begins.get()).isEqualTo(1);
        manager.commitFailure = new IllegalStateException("commit failed");
        assertThatThrownBy(() -> coordinator.admit(user, "reference", "key", "body", () -> "value"))
                .hasMessage("commit failed");
        assertThat(manager.begins.get()).isEqualTo(2);
    }

    @Test void databaseFailureIsNotRetriedAsBusy() {
        when(fence.tryLock(user)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("database unavailable"));
        assertThatThrownBy(() -> coordinator.admit(user, "reference", "key", "body", () -> "value"))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        assertThat(manager.begins.get()).isEqualTo(1);
        assertThat(manager.rollbacks.get()).isEqualTo(1);
    }

    @Test void rejectsOuterTransactionBeforeOpeningAttempt() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThatThrownBy(() -> coordinator.admit(user, "reference", "key", "body", () -> "value"))
                    .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
            assertThat(manager.begins.get()).isZero();
        } finally { TransactionSynchronizationManager.setActualTransactionActive(false); }
    }

    @Test void busyExhaustionDoesNotExecuteService() {
        when(fence.tryLock(user)).thenReturn(false);
        AtomicInteger writes = new AtomicInteger();
        assertThatThrownBy(() -> coordinator.admit(user, "reference", "key", "body", writes::incrementAndGet))
                .isInstanceOf(PublicAdmissionBusyException.class);
        assertThat(writes.get()).isZero();
        assertThat(manager.rollbacks.get()).isEqualTo(manager.begins.get());
    }

    static class Manager extends AbstractPlatformTransactionManager {
        final AtomicInteger begins = new AtomicInteger(), rollbacks = new AtomicInteger();
        CountDownLatch commitWait;
        RuntimeException commitFailure;
        protected Object doGetTransaction() { return new Object(); }
        protected void doBegin(Object transaction, TransactionDefinition definition) { begins.incrementAndGet(); }
        protected void doCommit(DefaultTransactionStatus status) {
            if (commitWait != null) {
                try { if (!commitWait.await(1, TimeUnit.SECONDS)) throw new IllegalStateException("commit wait expired"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }
            if (commitFailure != null) throw commitFailure;
        }
        protected void doRollback(DefaultTransactionStatus status) { rollbacks.incrementAndGet(); }
    }
}
