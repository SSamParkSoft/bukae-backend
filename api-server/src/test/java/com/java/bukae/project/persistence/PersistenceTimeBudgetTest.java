package com.java.bukae.project.persistence;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PersistenceTimeBudgetTest {
    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void networkBudgetStaysActiveThroughCommitAndRestoresOriginalValue() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.getNetworkTimeout()).thenReturn(7_000);
        TransactionSynchronizationManager.initSynchronization();

        PersistenceTimeBudget.applyToConnection(connection, 45_000);
        connection.commit();
        verify(connection).setNetworkTimeout(any(), eq(45_000));
        verify(connection, never()).setNetworkTimeout(any(), eq(7_000));
        synchronization().afterCompletion(TransactionSynchronization.STATUS_COMMITTED);

        var order = inOrder(connection);
        order.verify(connection).setNetworkTimeout(any(), eq(45_000));
        order.verify(connection).commit();
        order.verify(connection).setNetworkTimeout(any(), eq(7_000));
    }

    @Test
    void closedPoolProxyNeedsNoResetAfterHibernateReturnsConnection() throws Exception {
        Connection connection = mock(Connection.class);
        TransactionSynchronizationManager.initSynchronization();
        PersistenceTimeBudget.applyToConnection(connection, 45_000);
        when(connection.isClosed()).thenReturn(true);

        synchronization().afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        verify(connection, times(1)).setNetworkTimeout(any(), eq(45_000));
        verify(connection, never()).setNetworkTimeout(any(), eq(0));
    }

    @Test
    void resetFailureDiscardsConnectionWithoutChangingCommittedOutcome() throws Exception {
        Connection connection = mock(Connection.class);
        TransactionSynchronizationManager.initSynchronization();
        PersistenceTimeBudget.applyToConnection(connection, 45_000);
        doThrow(new SQLException("reset failed")).when(connection).setNetworkTimeout(any(), eq(0));

        synchronization().afterCompletion(TransactionSynchronization.STATUS_COMMITTED);

        verify(connection).close();
    }

    @Test
    void setupFailurePreventsQueriesWithUnboundedConnection() throws Exception {
        Connection connection = mock(Connection.class);
        TransactionSynchronizationManager.initSynchronization();
        doThrow(new SQLException("unsupported")).when(connection).setNetworkTimeout(any(), eq(45_000));

        assertThatThrownBy(() -> PersistenceTimeBudget.applyToConnection(connection, 45_000))
                .isInstanceOf(SQLException.class);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    void httpStatementAndLockBudgetsAreTransactionLocal() throws Exception {
        Connection connection = mock(Connection.class);
        java.sql.PreparedStatement statement = mock(java.sql.PreparedStatement.class);
        when(connection.prepareStatement(any(String.class))).thenReturn(statement);

        PersistenceTimeBudget.applyLocalStatementBudget(connection, 10_000, 2_000);

        verify(connection).prepareStatement("select set_config('statement_timeout', ?, true), set_config('lock_timeout', ?, true)");
        verify(statement).setString(1, "10000");
        verify(statement).setString(2, "2000");
        verify(statement).execute();
        verify(statement).close();
    }

    @Test
    void joinedCallbackCannotWidenDispatchSocketBudget() throws Exception {
        Connection connection = mock(Connection.class);
        TransactionSynchronizationManager.initSynchronization();
        PersistenceTimeBudget.applyToConnection(connection, 12_000);
        PersistenceTimeBudget.applyToConnection(connection, 45_000);
        verify(connection).setNetworkTimeout(any(), eq(12_000));
        verify(connection, never()).setNetworkTimeout(any(), eq(45_000));
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
    }

    private TransactionSynchronization synchronization() {
        return TransactionSynchronizationManager.getSynchronizations().getFirst();
    }
}
