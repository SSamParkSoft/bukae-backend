package com.java.bukae.project.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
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

    @Test
    void ideationEntitlementMigration_isIdempotentAndPreservesLegacyRows() throws Exception {
        UUID legacyId = UUID.randomUUID();
        String legacyPayload = "{\"schemaVersion\":\"reference-ideation.v1\",\"ideas\":[{\"type\":\"FORMAT_CREATION\"}]}";
        String migration = Files.readString(Path.of("../ops/database/2026-09-09-reference-ideation-artifact-entitlements.sql"));

        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE TABLE public.common_reference_analyses (common_analysis_id uuid PRIMARY KEY, result_payload jsonb)");
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO common_reference_analyses(common_analysis_id, result_payload) VALUES (?, ?::jsonb)")) {
                insert.setObject(1, legacyId);
                insert.setString(2, legacyPayload);
                insert.executeUpdate();
            }

            try (var statement = connection.createStatement()) {
                statement.execute(migration);
                statement.execute(migration);
                try (PreparedStatement select = connection.prepareStatement("""
                        SELECT common_analysis_id, result_payload = ?::jsonb AS payload_preserved,
                               prompt_unlocked_at IS NULL AS prompt_locked,
                               report_unlocked_at IS NULL AS report_locked
                        FROM common_reference_analyses
                        WHERE common_analysis_id = ?""")) {
                    select.setString(1, legacyPayload);
                    select.setObject(2, legacyId);
                    try (var result = select.executeQuery()) {
                        assertThat(result.next()).isTrue();
                        assertThat(result.getObject("common_analysis_id", UUID.class)).isEqualTo(legacyId);
                        assertThat(result.getBoolean("payload_preserved")).isTrue();
                        assertThat(result.getBoolean("prompt_locked")).isTrue();
                        assertThat(result.getBoolean("report_locked")).isTrue();
                    }
                }
                try (var columns = statement.executeQuery("""
                        SELECT column_name, is_nullable
                        FROM information_schema.columns
                        WHERE table_schema = 'public'
                          AND table_name = 'common_reference_analyses'
                          AND column_name IN ('prompt_unlocked_at', 'report_unlocked_at')
                        ORDER BY column_name
                        """)) {
                    assertThat(columns.next()).isTrue();
                    assertThat(columns.getString("is_nullable")).isEqualTo("YES");
                    assertThat(columns.next()).isTrue();
                    assertThat(columns.getString("is_nullable")).isEqualTo("YES");
                    assertThat(columns.next()).isFalse();
                }
            }

            UUID insertedId = UUID.randomUUID();
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO common_reference_analyses(common_analysis_id, result_payload) VALUES (?, ?::jsonb)")) {
                insert.setObject(1, insertedId);
                insert.setString(2, "{\"schemaVersion\":\"reference-ideation.v1\",\"ideas\":[]}");
                insert.executeUpdate();
            }
            try (PreparedStatement select = connection.prepareStatement("""
                    SELECT prompt_unlocked_at, report_unlocked_at
                    FROM common_reference_analyses
                    WHERE common_analysis_id = ?""")) {
                select.setObject(1, insertedId);
                try (var result = select.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getTimestamp("prompt_unlocked_at")).isNull();
                    assertThat(result.getTimestamp("report_unlocked_at")).isNull();
                }
            }
        }
    }
}
