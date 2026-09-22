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
class HistoryMetadataMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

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
