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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class HistoryMetadataMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.6-alpine");

    @Test
    void resultSchemaVersionMigrationPreservesLegacyRowsAndTracksRawWrites() throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE reference_analyses (id integer PRIMARY KEY, result_payload jsonb)");
            try {
                statement.executeUpdate("""
                        INSERT INTO reference_analyses VALUES
                        (1, '{"schemaVersion":"reference_analysis.v3"}'),
                        (2, '{"schemaVersion":"reference_analysis.v2"}'),
                        (3, '{}'), (4, NULL), (5, 'null'), (6, '42'), (7, '[]'),
                        (8, '{"schemaVersion":null}'), (9, '{"schemaVersion":3}'),
                        (10, '{"schemaVersion":{"bad":true}}'), (11, '"scalar"')
                        """);
                String migration = Files.readString(Path.of(
                        "../ops/database/2026-10-14-reference-result-schema-version.sql"));
                statement.execute(migration);
                statement.execute(migration);
                try (var result = statement.executeQuery("""
                        SELECT count(*) AS rows,
                               count(*) FILTER (WHERE result_schema_version IS DISTINCT FROM
                                                       (result_payload ->> 'schemaVersion')) AS mismatches
                        FROM reference_analyses
                        """)) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getInt("rows")).isEqualTo(11);
                    assertThat(result.getInt("mismatches")).isZero();
                }
                statement.executeUpdate("""
                        UPDATE reference_analyses SET result_payload = '{"schemaVersion":"reference_analysis.v3"}'
                        WHERE id = 2
                        """);
                statement.executeUpdate("""
                        INSERT INTO reference_analyses (id, result_payload)
                        VALUES (12, '{"schemaVersion":"reference_analysis.v3"}')
                        """);
                try (var result = statement.executeQuery("""
                        SELECT count(*) FROM reference_analyses
                        WHERE id IN (2, 12) AND result_schema_version = 'reference_analysis.v3'
                        """)) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getInt(1)).isEqualTo(2);
                }
                statement.executeUpdate("UPDATE reference_analyses SET result_payload = NULL WHERE id = 1");
                try (var result = statement.executeQuery(
                        "SELECT result_schema_version FROM reference_analyses WHERE id = 1")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString(1)).isNull();
                }
                assertThatThrownBy(() -> statement.executeUpdate(
                        "UPDATE reference_analyses SET result_schema_version = 'forged' WHERE id = 1"))
                        .isInstanceOf(java.sql.SQLException.class);
            } finally {
                statement.execute("ROLLBACK");
                statement.execute("DROP TABLE reference_analyses");
            }
        }
    }

    @Test
    void resultSchemaVersionMigrationRejectsExistingWritableColumn() throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE reference_analyses (result_payload jsonb, result_schema_version text)");
            try {
                String migration = Files.readString(Path.of(
                        "../ops/database/2026-10-14-reference-result-schema-version.sql"));
                assertThatThrownBy(() -> statement.execute(migration))
                        .isInstanceOf(java.sql.SQLException.class)
                        .hasMessageContaining("result_schema_version must be the expected stored generated text column");
            } finally {
                statement.execute("ROLLBACK");
                statement.execute("DROP TABLE reference_analyses");
            }
        }
    }

    @Test
    void migrationIsRerunnableAndJoinDeletesCascadeWithoutDeletingHistoryItems() throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE projects (project_id uuid PRIMARY KEY)");
            statement.execute("CREATE TABLE reference_categories (category_id uuid PRIMARY KEY)");
            statement.execute("CREATE TABLE common_reference_analyses (common_analysis_id uuid PRIMARY KEY)");
            statement.execute("CREATE ROLE anon");
            statement.execute("CREATE ROLE authenticated");
            statement.execute("ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO anon, authenticated");

            UUID projectId = UUID.randomUUID();
            UUID commonId = UUID.randomUUID();
            UUID categoryId = UUID.randomUUID();
            statement.executeUpdate("INSERT INTO projects VALUES ('" + projectId + "')");
            statement.executeUpdate("INSERT INTO common_reference_analyses VALUES ('" + commonId + "')");
            statement.executeUpdate("INSERT INTO reference_categories VALUES ('" + categoryId + "')");

            String migration = Files.readString(Path.of("../ops/database/2026-09-22-history-metadata.sql"));
            statement.execute(migration);
            statement.executeUpdate("""
                    UPDATE common_reference_analyses
                    SET memo = 'saved memo', categories_customized = true
                    WHERE common_analysis_id = '%s'
                    """.formatted(commonId));
            statement.executeUpdate("INSERT INTO project_reference_categories VALUES ('%s','%s')"
                    .formatted(projectId, categoryId));
            statement.executeUpdate("INSERT INTO common_reference_analysis_categories VALUES ('%s','%s')"
                    .formatted(commonId, categoryId));

            statement.execute(migration);

            try (var result = statement.executeQuery("""
                    SELECT count(*)
                    FROM pg_class
                    WHERE oid IN (
                        'project_reference_categories'::regclass,
                        'common_reference_analysis_categories'::regclass
                    ) AND relrowsecurity
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getInt(1)).isEqualTo(2);
            }
            try (var result = statement.executeQuery("""
                    SELECT count(*)
                    FROM (VALUES ('anon'), ('authenticated')) AS roles(name)
                    CROSS JOIN (VALUES ('public.project_reference_categories'),
                                       ('public.common_reference_analysis_categories')) AS tables(name)
                    WHERE has_table_privilege(roles.name, tables.name,
                        'SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER')
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getInt(1)).isZero();
            }

            try (var result = statement.executeQuery("""
                    SELECT memo, categories_customized
                    FROM common_reference_analyses
                    WHERE common_analysis_id = '%s'
                    """.formatted(commonId))) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("memo")).isEqualTo("saved memo");
                assertThat(result.getBoolean("categories_customized")).isTrue();
            }
            try (var result = statement.executeQuery("""
                    SELECT count(*)
                    FROM pg_constraint
                    WHERE conrelid IN (
                        'project_reference_categories'::regclass,
                        'common_reference_analysis_categories'::regclass
                    )
                      AND contype = 'f'
                      AND confdeltype = 'c'
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getInt(1)).isEqualTo(4);
            }

            statement.executeUpdate("DELETE FROM reference_categories WHERE category_id = '" + categoryId + "'");
            try (var result = statement.executeQuery("""
                    SELECT
                        (SELECT count(*) FROM project_reference_categories) AS project_links,
                        (SELECT count(*) FROM common_reference_analysis_categories) AS common_links,
                        (SELECT count(*) FROM projects) AS projects,
                        (SELECT count(*) FROM common_reference_analyses) AS common_items
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getInt("project_links")).isZero();
                assertThat(result.getInt("common_links")).isZero();
                assertThat(result.getInt("projects")).isOne();
                assertThat(result.getInt("common_items")).isOne();
            }
        }
    }
}
