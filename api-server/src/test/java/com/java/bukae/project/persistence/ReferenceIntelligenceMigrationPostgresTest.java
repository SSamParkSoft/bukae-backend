package com.java.bukae.project.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class ReferenceIntelligenceMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void forwardMigration_preservesSourceAndEnforcesReceiptContract() throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE TABLE users (id uuid PRIMARY KEY)");
                String migration = Files.readString(Path.of("../ops/database/2026-07-30-reference-intelligence-schema.sql"));
                statement.execute(migration);
            }

            UUID userId = UUID.randomUUID();
            UUID sourceId = UUID.randomUUID();
            UUID analysisId = UUID.randomUUID();
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO users(id) VALUES ('" + userId + "')");
                statement.executeUpdate("""
                        INSERT INTO reference_analyses(
                            reference_analysis_id,user_id,source_id,source_url,platform,platform_video_id,
                            title,status,idempotency_key,created_at,updated_at)
                        VALUES ('%s','%s','%s','https://youtu.be/reference','YOUTUBE','reference',
                            'historical reference','COMPLETED','migration-test',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                        """.formatted(analysisId, userId, sourceId));
                statement.executeUpdate("""
                        INSERT INTO reference_cleanup_receipts(
                            receipt_id,receipt_version,source_id,work_file_id,cleanup_status,idempotency_key,
                            deadline_at,recorded_at,attempt,created_at,updated_at)
                        VALUES ('%s','reference_cleanup_receipt.v1','%s','work-1','DELETED','receipt-1',
                            CURRENT_TIMESTAMP + INTERVAL '24 hours',CURRENT_TIMESTAMP,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                        """.formatted(UUID.randomUUID(), sourceId));
                try (var result = statement.executeQuery(
                        "SELECT source_id, cleanup_status FROM reference_cleanup_receipts WHERE work_file_id='work-1'")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getObject("source_id", UUID.class)).isEqualTo(sourceId);
                    assertThat(result.getString("cleanup_status")).isEqualTo("DELETED");
                }
            }

            assertThatThrownBy(() -> {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("""
                            INSERT INTO reference_cleanup_receipts(
                                receipt_id,receipt_version,source_id,work_file_id,cleanup_status,idempotency_key,
                                deadline_at,recorded_at,attempt,created_at,updated_at)
                            VALUES ('%s','reference_cleanup_receipt.v1','%s','work-1','DELETED','receipt-duplicate',
                                CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                            """.formatted(UUID.randomUUID(), sourceId));
                }
            }).isInstanceOf(SQLException.class);
        }
    }
}
