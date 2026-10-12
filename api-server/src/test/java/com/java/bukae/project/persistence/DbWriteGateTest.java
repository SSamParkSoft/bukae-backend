package com.java.bukae.project.persistence;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.BeanFactoryTransactionAttributeSourceAdvisor;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;

class DbWriteGateTest {
    @AfterEach void clear() { Thread.interrupted(); }

    @Test void nestedLeaseDoesNotReacquireAndFailuresReleasePermit() {
        DbWriteGate gate = new DbWriteGate(1, 0);
        assertThatThrownBy(() -> {
            try (var outer = gate.enter(); var inner = gate.enter()) {
                assertBusyOnOtherThread(gate);
                throw new IllegalArgumentException("rollback");
            }
        }).isInstanceOf(IllegalArgumentException.class);
        try (var lease = gate.enter()) { assertBusyOnOtherThread(gate); }
    }

    @Test void interruptedAdmissionPreservesInterruptAndDoesNotLeakPermit() {
        DbWriteGate gate = new DbWriteGate(1, 100);
        Thread.currentThread().interrupt();
        assertThatThrownBy(gate::enter).isInstanceOf(DbWriteBusyException.class);
        assertThat(Thread.interrupted()).isTrue();
        try (var ignored = gate.enter()) { assertBusyOnOtherThread(gate); }
    }

    @Test void existingCallerTransactionRetainsLeaseThroughItsCompletion() {
        DbWriteGate gate = new DbWriteGate(1, 0);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            try (var ignored = gate.enter()) { }
            assertBusyOnOtherThread(gate);
            var synchronizations = TransactionSynchronizationManager.getSynchronizations();
            synchronizations.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        try (var ignored = gate.enter()) { }
    }

    @Test void aspectEntersBeforeBeginAndReleasesAfterCommitAndAfterCompletion() {
        verifyProxy(false);
    }

    @Test void aspectReleasesAfterRollback() { verifyProxy(true); }

    private void verifyProxy(boolean fail) {
        DbWriteGate gate = new DbWriteGate(1, 0);
        List<String> events = new ArrayList<>();
        FakeManager manager = new FakeManager(gate, events);
        Probe target = new Probe(gate, events);
        Probe proxy = proxy(target, gate, manager);
        target.self = proxy;
        if (fail) assertThatThrownBy(() -> proxy.root(true)).isInstanceOf(IllegalArgumentException.class);
        else proxy.root(false);
        assertThat(events).containsSubsequence("BEGIN", "BODY", "NESTED", "SUSPEND", "BEGIN", "NEW", "COMMIT", "RESUME",
                fail ? "ROLLBACK" : "COMMIT", "COMPLETION");
        try (var ignored = gate.enter()) { }
    }

    private Probe proxy(Probe target, DbWriteGate gate, FakeManager manager) {
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(new DbWriteBoundaryAspect(gate));
        var attributes = new AnnotationTransactionAttributeSource();
        var advisor = new BeanFactoryTransactionAttributeSourceAdvisor();
        advisor.setTransactionAttributeSource(attributes);
        advisor.setAdvice(new TransactionInterceptor(manager, attributes));
        factory.addAdvisor(advisor);
        return factory.getProxy();
    }

    private static void assertBusyOnOtherThread(DbWriteGate gate) {
        try (var executor = Executors.newSingleThreadExecutor()) {
            assertThatCode(() -> executor.submit(() -> {
                assertThatThrownBy(gate::enter).isInstanceOf(DbWriteBusyException.class);
            }).get()).doesNotThrowAnyException();
        }
    }

    public static class Probe {
        private final DbWriteGate gate;
        private final List<String> events;
        Probe self;
        Probe(DbWriteGate gate, List<String> events) { this.gate = gate; this.events = events; }
        @DbWriteBoundary @Transactional public void root(boolean fail) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("BODY");
            self.join();
            self.fresh();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    events.add("COMPLETION");
                    assertBusyOnOtherThread(gate);
                }
            });
            if (fail) throw new IllegalArgumentException("rollback");
        }
        @DbWriteBoundary @Transactional public void join() { events.add("NESTED"); }
        @DbWriteBoundary @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void fresh() { events.add("NEW"); assertBusyOnOtherThread(gate); }
    }

    private static class FakeManager extends AbstractPlatformTransactionManager {
        private final ThreadLocal<Tx> current = new ThreadLocal<>();
        private final DbWriteGate gate;
        private final List<String> events;
        FakeManager(DbWriteGate gate, List<String> events) { this.gate = gate; this.events = events; }
        @Override protected Object doGetTransaction() {
            Tx tx = current.get(); return tx != null ? tx : new Tx();
        }
        @Override protected boolean isExistingTransaction(Object transaction) { return ((Tx) transaction).active; }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) {
            assertBusyOnOtherThread(gate);
            ((Tx) transaction).active = true; current.set((Tx) transaction); events.add("BEGIN");
        }
        @Override protected void doCommit(DefaultTransactionStatus status) { events.add("COMMIT"); assertBusyOnOtherThread(gate); }
        @Override protected void doRollback(DefaultTransactionStatus status) { events.add("ROLLBACK"); assertBusyOnOtherThread(gate); }
        @Override protected Object doSuspend(Object transaction) { current.remove(); events.add("SUSPEND"); return transaction; }
        @Override protected void doResume(Object transaction, Object suspended) { current.set((Tx) suspended); events.add("RESUME"); }
        @Override protected void doCleanupAfterCompletion(Object transaction) { ((Tx) transaction).active = false; current.remove(); }
        static class Tx { boolean active; }
    }
}
