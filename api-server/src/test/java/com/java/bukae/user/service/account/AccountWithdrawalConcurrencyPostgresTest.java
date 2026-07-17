package com.java.bukae.user.service.account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountWithdrawalConcurrencyPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private DataSource dataSource;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().execute("DROP TABLE IF EXISTS withdrawal_blockers");
            connection.createStatement().execute("DROP TABLE IF EXISTS users");
            connection.createStatement().execute("CREATE TABLE users (id uuid PRIMARY KEY, status varchar(20) NOT NULL)");
            connection.createStatement().execute("CREATE TABLE withdrawal_blockers (user_id uuid PRIMARY KEY REFERENCES users(id))");
        }
    }

    @Test
    void blockerCreatorOwnsFenceFirst_withdrawalWaitsThenSeesLatestBlocker() throws Exception {
        UUID userId = UUID.randomUUID();
        insertUser(userId, "ACTIVE");
        CountDownLatch creatorLocked = new CountDownLatch(1);
        CountDownLatch withdrawalStarted = new CountDownLatch(1);
        CountDownLatch releaseCreator = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> creator = executor.submit(() -> {
                try (Connection connection = begin()) {
                    lock(connection, userId);
                    creatorLocked.countDown();
                    insertBlocker(connection, userId);
                    withdrawalStarted.await();
                    releaseCreator.await();
                    connection.commit();
                    return true;
                }
            });
            creatorLocked.await();
            Future<Boolean> withdrawal = executor.submit(() -> {
                withdrawalStarted.countDown();
                try (Connection connection = begin()) {
                    lock(connection, userId);
                    boolean blocked = blockerExists(connection, userId);
                    connection.commit();
                    return blocked;
                }
            });
            withdrawalStarted.await();
            releaseCreator.countDown();
            assertThat(creator.get()).isTrue();
            assertThat(withdrawal.get()).isTrue();
        }
    }

    @Test
    void withdrawalOwnsFenceFirst_commitsThenBlockerCreatorFailsClosedOnInactiveUser() throws Exception {
        UUID userId = UUID.randomUUID();
        insertUser(userId, "ACTIVE");
        CountDownLatch withdrawalCommitted = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> withdrawal = executor.submit(() -> {
                try (Connection connection = begin()) {
                    lock(connection, userId);
                    updateStatus(connection, userId, "WITHDRAWN");
                    connection.commit();
                    withdrawalCommitted.countDown();
                    return true;
                }
            });
            Future<Boolean> blockerCreator = executor.submit(() -> {
                withdrawalCommitted.await();
                try (Connection connection = begin()) {
                    lock(connection, userId);
                    if (!"ACTIVE".equals(readStatus(connection, userId))) {
                        connection.rollback();
                        return false;
                    }
                    insertBlocker(connection, userId);
                    connection.commit();
                    return true;
                }
            });
            assertThat(withdrawal.get()).isTrue();
            assertThat(blockerCreator.get()).isFalse();
        }
        assertThat(readStatus(userId)).isEqualTo("WITHDRAWN");
        assertThat(blockerExists(userId)).isFalse();
    }

    private Connection begin() throws Exception {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        return connection;
    }

    private void lock(Connection connection, UUID userId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT pg_advisory_xact_lock(hashtextextended(CAST(? AS text), 936))")) {
            statement.setObject(1, userId);
            statement.executeQuery().close();
        }
    }

    private void insertUser(UUID userId, String status) throws Exception {
        try (Connection connection = begin()) {
            updateStatus(connection, userId, status);
            connection.commit();
        }
    }

    private void insertBlocker(Connection connection, UUID userId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO withdrawal_blockers(user_id) VALUES (?)")) {
            statement.setObject(1, userId);
            statement.executeUpdate();
        }
    }

    private void updateStatus(Connection connection, UUID userId, String status) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO users(id, status) VALUES (?, ?) ON CONFLICT (id) DO UPDATE SET status = EXCLUDED.status")) {
            statement.setObject(1, userId);
            statement.setString(2, status);
            statement.executeUpdate();
        }
    }

    private boolean blockerExists(Connection connection, UUID userId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT EXISTS (SELECT 1 FROM withdrawal_blockers WHERE user_id = ?)")) {
            statement.setObject(1, userId);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getBoolean(1);
            }
        }
    }

    private String readStatus(Connection connection, UUID userId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("SELECT status FROM users WHERE id = ?")) {
            statement.setObject(1, userId);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getString(1);
            }
        }
    }

    private String readStatus(UUID userId) throws Exception {
        try (Connection connection = begin()) {
            String status = readStatus(connection, userId);
            connection.rollback();
            return status;
        }
    }

    private boolean blockerExists(UUID userId) throws Exception {
        try (Connection connection = begin()) {
            boolean exists = blockerExists(connection, userId);
            connection.rollback();
            return exists;
        }
    }
}
