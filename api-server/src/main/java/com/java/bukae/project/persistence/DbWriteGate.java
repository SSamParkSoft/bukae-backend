package com.java.bukae.project.persistence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@lombok.extern.slf4j.Slf4j
@Component
public class DbWriteGate {
    private final Semaphore permits;
    private final long waitMillis;
    private final ThreadLocal<Boolean> owner = new ThreadLocal<>();

    @org.springframework.beans.factory.annotation.Autowired
    public DbWriteGate(@Value("${app.temporal.persistence-max-concurrent-activities:16}") int capacity) {
        this(capacity, 2_000);
        log.info("Database write gate capacity={} admission_wait_ms={}", capacity, waitMillis);
    }

    public DbWriteGate(int capacity, long waitMillis) {
        if (capacity < 1 || waitMillis < 0) throw new IllegalArgumentException("Invalid DB write gate limits");
        this.permits = new Semaphore(capacity, true);
        this.waitMillis = waitMillis;
    }

    public Lease enter() {
        if (Boolean.TRUE.equals(owner.get())) return () -> {};
        try {
            // An existing caller transaction must not wait while holding a connection.
            long wait = TransactionSynchronizationManager.isActualTransactionActive() ? 0 : waitMillis;
            if (!permits.tryAcquire(wait, TimeUnit.MILLISECONDS)) throw new DbWriteBusyException();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new DbWriteBusyException(interrupted);
        }
        owner.set(true);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) { release(); }
            });
            return () -> {};
        }
        return this::release;
    }

    private void release() {
        if (Boolean.TRUE.equals(owner.get())) {
            owner.remove();
            permits.release();
        }
    }

    public interface Lease extends AutoCloseable { @Override void close(); }
}
