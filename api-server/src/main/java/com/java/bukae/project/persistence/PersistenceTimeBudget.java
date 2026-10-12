package com.java.bukae.project.persistence;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Executor;

/**
 * Persistence callbacks only. Spring's transaction timeout supplies Hibernate's
 * remaining statement budget. JDBC network timeout also covers a blocked COMMIT.
 * This bounds individual socket waits, not total transaction wall-clock time.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersistenceTimeBudget {
    public static final int TRANSACTION_TIMEOUT_SECONDS = 30;
    private static final int NETWORK_TIMEOUT_MILLIS = 45_000;
    private static final Executor DIRECT_EXECUTOR = Runnable::run;
    private final EntityManager entityManager;

    public void apply() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Persistence time budget requires an active transaction");
        }
        entityManager.unwrap(Session.class).doWork(
                connection -> applyToConnection(connection, NETWORK_TIMEOUT_MILLIS));
    }

    static void applyToConnection(Connection connection, int networkTimeoutMillis) throws SQLException {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Persistence time budget requires transaction synchronization");
        }
        int originalTimeout = connection.getNetworkTimeout();
        connection.setNetworkTimeout(DIRECT_EXECUTOR, networkTimeoutMillis);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                try {
                    // Hibernate may already have returned the proxy. Hikari resets
                    // its tracked network timeout on close before pooled reuse.
                    if (!connection.isClosed()) {
                        connection.setNetworkTimeout(DIRECT_EXECUTOR, originalTimeout);
                    }
                } catch (SQLException resetFailure) {
                    // Never replace a committed domain outcome with a reset error.
                    // Hikari close retries dirty-state reset and evicts on failure.
                    log.warn("Persistence connection timeout reset failed; discarding connection", resetFailure);
                    try {
                        connection.close();
                    } catch (SQLException closeFailure) {
                        log.warn("Persistence connection discard failed", closeFailure);
                    }
                }
            }
        });
    }
}
