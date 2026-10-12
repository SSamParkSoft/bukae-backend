package com.java.bukae.project.persistence;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/** Bounds only the database portion; callers perform Temporal RPC outside execute. */
public class DbWriteTransactionTemplate extends TransactionTemplate {
    private final DbWriteGate gate;
    private final PersistenceTimeBudget budget;

    public DbWriteTransactionTemplate(PlatformTransactionManager manager, DbWriteGate gate, PersistenceTimeBudget budget) {
        super(manager);
        this.gate = gate;
        this.budget = budget;
        setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        setTimeout(PersistenceTimeBudget.HTTP_TRANSACTION_TIMEOUT_SECONDS);
    }

    @Override public <T> T execute(TransactionCallback<T> action) {
        try (DbWriteGate.Lease ignored = gate.enter()) {
            return super.execute(status -> {
                budget.applyHttp();
                return action.doInTransaction(status);
            });
        }
    }
}
