package com.java.bukae.project.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class ReferenceArtifactUnlockPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void entitlementColumns_areNullableAndLegacyRowsStartLocked() throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE TABLE reference_analyses (reference_analysis_id uuid PRIMARY KEY)");
                statement.execute(Files.readString(Path.of("../ops/database/2026-08-20-reference-artifact-entitlements.sql")));
                UUID analysisId = UUID.randomUUID();
                statement.executeUpdate("INSERT INTO reference_analyses(reference_analysis_id) VALUES ('" + analysisId + "')");
                try (var result = statement.executeQuery(
                        "SELECT prompt_unlocked_at, report_unlocked_at FROM reference_analyses WHERE reference_analysis_id='" + analysisId + "'")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getTimestamp("prompt_unlocked_at")).isNull();
                    assertThat(result.getTimestamp("report_unlocked_at")).isNull();
                }
            }
        }
    }
}
