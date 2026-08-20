package com.java.bukae.project.persistence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class ReferenceAnalysisDurationMigrationPostgresTest {

    private static final Path MIGRATION = Path.of(
            "../ops/database/2026-08-19-reference-analysis-duration-numeric.sql");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @BeforeEach
    void resetSchema() throws SQLException {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS public.reference_analyses");
            statement.execute("CREATE TABLE public.reference_analyses (duration_sec double precision)");
        }
    }

    @Test
    void guardedMigration_convertsExactlyRepresentableDuration() throws Exception {
        insertDuration("84.123");

        executeMigration();

        try (Connection connection = connection();
             var type = connection.prepareStatement("""
                     SELECT data_type, numeric_precision, numeric_scale
                     FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name = 'reference_analyses'
                       AND column_name = 'duration_sec'
                     """);
             var value = connection.prepareStatement(
                     "SELECT duration_sec FROM public.reference_analyses")) {
            try (var result = type.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("data_type")).isEqualTo("numeric");
                assertThat(result.getInt("numeric_precision")).isEqualTo(8);
                assertThat(result.getInt("numeric_scale")).isEqualTo(3);
            }
            try (var result = value.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getBigDecimal("duration_sec"))
                        .isEqualByComparingTo(new BigDecimal("84.123"));
            }
        }
    }

    @Test
    void guardedMigration_abortsBeforeRoundingUnsafeDuration() throws Exception {
        insertDuration("84.1234");

        assertThatThrownBy(this::executeMigration)
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("not exactly representable");

        assertLegacyDurationUnchanged("84.1234");
    }

    @Test
    void guardedMigration_abortsWhenColumnIsNotExpectedLegacyType() throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("DROP TABLE public.reference_analyses");
            statement.execute("CREATE TABLE public.reference_analyses (duration_sec numeric(38,2))");
        }

        assertThatThrownBy(this::executeMigration)
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("expected reference_analyses.duration_sec to be double precision");

        try (Connection connection = connection();
             var statement = connection.createStatement();
             var result = statement.executeQuery("""
                     SELECT data_type, numeric_precision, numeric_scale
                     FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name = 'reference_analyses'
                       AND column_name = 'duration_sec'
                     """)) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString("data_type")).isEqualTo("numeric");
            assertThat(result.getInt("numeric_precision")).isEqualTo(38);
            assertThat(result.getInt("numeric_scale")).isEqualTo(2);
        }
    }

    private void insertDuration(String duration) throws SQLException {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO public.reference_analyses(duration_sec) VALUES (" + duration + ")");
        }
    }

    private void executeMigration() throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute(Files.readString(MIGRATION));
        }
    }

    private void assertLegacyDurationUnchanged(String expected) throws SQLException {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            try (var type = statement.executeQuery(
                    "SELECT format_type(a.atttypid, a.atttypmod) "
                            + "FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid "
                            + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                            + "WHERE n.nspname = 'public' AND c.relname = 'reference_analyses' "
                            + "AND a.attname = 'duration_sec'")) {
                assertThat(type.next()).isTrue();
                assertThat(type.getString(1)).isEqualTo("double precision");
            }
            try (var value = statement.executeQuery(
                    "SELECT duration_sec::text FROM public.reference_analyses")) {
                assertThat(value.next()).isTrue();
                assertThat(value.getString(1)).isEqualTo(expected);
            }
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
