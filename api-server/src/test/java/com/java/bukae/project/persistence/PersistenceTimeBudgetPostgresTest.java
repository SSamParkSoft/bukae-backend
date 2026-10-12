package com.java.bukae.project.persistence;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.jdbc.Work;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class PersistenceTimeBudgetPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @AfterEach
    void clearSynchronization() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void httpBudgetLetsSixSecondStatementFinishAndPostgresCancelBeforeSocketWithoutReplacingConnection() throws Exception {
        try (HikariDataSource pool = pool()) {
            int originalTimeout;
            int backendPid;
            TransactionSynchronizationManager.initSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try (Connection connection = pool.getConnection()) {
                originalTimeout = connection.getNetworkTimeout();
                backendPid = backendPid(connection);
                connection.setAutoCommit(false);
                EntityManager entityManager = mock(EntityManager.class);
                Session session = mock(Session.class);
                when(entityManager.unwrap(Session.class)).thenReturn(session);
                doAnswer(invocation -> {
                    invocation.getArgument(0, Work.class).execute(connection);
                    return null;
                }).when(session).doWork(any(Work.class));

                new PersistenceTimeBudget(entityManager).applyHttp();

                assertThat(connection.getNetworkTimeout()).isEqualTo(12_000);
                try (var statement = connection.createStatement()) {
                    // Use JDBC directly so this test isolates production LOCAL/server vs socket deadlines.
                    assertThat(statement.getQueryTimeout()).isZero();
                    statement.execute("select pg_sleep(6)");
                    SQLException cancellation = assertThrows(SQLException.class,
                            () -> statement.execute("select pg_sleep(15)"));
                    assertThat(cancellation.getSQLState()).isEqualTo("57014");
                    assertThat(cancellation.getMessage()).contains("statement timeout");
                    assertThat(connection.isClosed()).isFalse();
                }
                connection.rollback();
                complete(TransactionSynchronization.STATUS_ROLLED_BACK);
                assertThat(connection.getNetworkTimeout()).isEqualTo(originalTimeout);
            }
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
            try (Connection reused = pool.getConnection()) {
                assertThat(backendPid(reused)).isEqualTo(backendPid);
                assertThat(reused.getNetworkTimeout()).isEqualTo(originalTimeout);
                try (var statement = reused.createStatement();
                     var result = statement.executeQuery(
                             "select current_setting('statement_timeout'), current_setting('lock_timeout')")) {
                    result.next();
                    assertThat(result.getString(1)).isEqualTo("0");
                    assertThat(result.getString(2)).isEqualTo("0");
                }
            }
        }
    }

    @Test
    void returnedHikariConnectionRestoresNetworkTimeoutBeforePooledReuse() throws Exception {
        try (HikariDataSource pool = pool()) {
            TransactionSynchronizationManager.initSynchronization();
            int originalTimeout;
            int backendPid;
            try (Connection connection = pool.getConnection()) {
                originalTimeout = connection.getNetworkTimeout();
                backendPid = backendPid(connection);
                PersistenceTimeBudget.applyToConnection(connection, 1_000);
                assertThat(connection.getNetworkTimeout()).isEqualTo(1_000);
                connection.setAutoCommit(false);
                connection.commit();
            }
            // Hibernate can release the pool proxy during commit, before this hook.
            complete(TransactionSynchronization.STATUS_COMMITTED);
            try (Connection reused = pool.getConnection()) {
                assertThat(backendPid(reused)).isEqualTo(backendPid);
                assertThat(reused.getNetworkTimeout()).isEqualTo(originalTimeout);
            }
        }
    }

    @Test
    void networkTimeoutInterruptsBlockedStatementAndPoolReplacesBrokenConnection() throws Exception {
        try (HikariDataSource pool = pool()) {
            TransactionSynchronizationManager.initSynchronization();
            int backendPid;
            try (Connection connection = pool.getConnection()) {
                backendPid = backendPid(connection);
                PersistenceTimeBudget.applyToConnection(connection, 1_000);
                assertThatThrownBy(() -> connection.createStatement().execute("select pg_sleep(10)"))
                        .isInstanceOf(SQLException.class);
            }
            complete(TransactionSynchronization.STATUS_ROLLED_BACK);
            try (Connection replacement = pool.getConnection()) {
                assertThat(backendPid(replacement)).isNotEqualTo(backendPid);
                assertThat(replacement.getNetworkTimeout()).isZero();
            }
        }
    }

    @Test
    void networkTimeoutAlsoInterruptsCommitWaitingOnDeferredTrigger() throws Exception {
        try (HikariDataSource pool = pool(); Connection connection = pool.getConnection()) {
            try (var statement = connection.createStatement()) {
                statement.execute("create table commit_budget_probe (id integer)");
                statement.execute("""
                        create function commit_budget_delay() returns trigger language plpgsql as $$
                        begin perform pg_sleep(10); return new; end $$
                        """);
                statement.execute("""
                        create constraint trigger commit_budget_delay_trigger
                        after insert on commit_budget_probe deferrable initially deferred
                        for each row execute function commit_budget_delay()
                        """);
            }
            TransactionSynchronizationManager.initSynchronization();
            PersistenceTimeBudget.applyToConnection(connection, 1_000);
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("insert into commit_budget_probe values (1)");
            }
            assertThatThrownBy(connection::commit).isInstanceOf(SQLException.class);
            complete(TransactionSynchronization.STATUS_UNKNOWN);
        }
    }

    private static void complete(int status) {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(synchronization -> synchronization.afterCompletion(status));
    }

    private static int backendPid(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var result = statement.executeQuery("select pg_backend_pid()")) {
            result.next();
            return result.getInt(1);
        }
    }

    private static HikariDataSource pool() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(0);
        return new HikariDataSource(config);
    }
}
