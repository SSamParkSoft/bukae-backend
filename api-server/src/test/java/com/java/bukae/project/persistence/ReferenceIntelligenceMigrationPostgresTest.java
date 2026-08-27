package com.java.bukae.project.persistence;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceCategory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.util.Map;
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
                statement.execute("CREATE TABLE projects (project_id uuid PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id), updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP)");
                statement.execute("CREATE TABLE brief_versions (brief_version_id uuid PRIMARY KEY)");
                statement.execute("CREATE TABLE project_workflow_outbox (outbox_id uuid PRIMARY KEY)");
                statement.execute("CREATE TABLE generation_requests (generation_request_id uuid PRIMARY KEY)");
                statement.execute("CREATE TABLE credit_events (event_id uuid PRIMARY KEY)");
                statement.execute(Files.readString(Path.of("../ops/database/2026-07-30-reference-intelligence-schema.sql")));
                statement.execute(Files.readString(Path.of("../ops/database/2026-08-14-reference-analysis-title-nullable.sql")));
                statement.execute(Files.readString(Path.of("../ops/database/2026-08-01-reference-analysis-dispatch.sql")));
                statement.execute(Files.readString(Path.of("../ops/database/2026-08-01-reference-gallery-contracts.sql")));
                statement.execute(Files.readString(Path.of("../ops/database/2026-08-20-reference-artifact-entitlements.sql")));
                statement.execute(Files.readString(Path.of("../ops/database/2026-08-27-reference-analysis-contract-version.sql")));
            }

            UUID userId = UUID.randomUUID();
            UUID sourceId = UUID.randomUUID();
            UUID analysisId = UUID.randomUUID();
            UUID nullTitleAnalysisId = UUID.randomUUID();
            UUID nullTitleSourceId = UUID.randomUUID();
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO users(id) VALUES ('" + userId + "')");
                statement.executeUpdate("""
                        INSERT INTO reference_analyses(
                            reference_analysis_id,user_id,source_id,source_url,platform,platform_video_id,
                            title,duration_sec,status,idempotency_key,created_at,updated_at)
                        VALUES ('%s','%s','%s','https://youtu.be/reference','YOUTUBE','reference',
                            'historical reference',84.123,'COMPLETED','migration-test',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                        """.formatted(analysisId, userId, sourceId));
                try (var result = statement.executeQuery(
                        "SELECT duration_sec FROM reference_analyses WHERE reference_analysis_id='" + analysisId + "'")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getBigDecimal("duration_sec"))
                            .isEqualByComparingTo(new BigDecimal("84.123"));
                }
                statement.executeUpdate("""
                        INSERT INTO reference_analyses(
                            reference_analysis_id,user_id,source_id,source_url,platform,platform_video_id,
                            title,status,idempotency_key,created_at,updated_at)
                        VALUES ('%s','%s','%s','https://youtu.be/source-only','YOUTUBE','source-only',
                            NULL,'QUEUED','migration-null-title',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                        """.formatted(nullTitleAnalysisId, userId, nullTitleSourceId));
                try (var result = statement.executeQuery(
                        "SELECT title FROM reference_analyses WHERE reference_analysis_id='" + nullTitleAnalysisId + "'")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString("title")).isNull();
                }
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

            UUID dispatchId = UUID.randomUUID();
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO reference_analysis_dispatches(
                            reference_analysis_dispatch_id,reference_analysis_id,user_id,idempotency_key,
                            request_hash,workflow_id,workflow_input,status,attempt_count,next_attempt_at,
                            created_at,updated_at)
                        VALUES ('%s','%s','%s','dispatch-key','hash','reference-analysis:%s',
                            '{"schemaVersion":"reference-analysis-pipeline.v1"}'::jsonb,'PENDING',0,
                            CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                        """.formatted(dispatchId, analysisId, userId, analysisId));
                try (var result = statement.executeQuery(
                        "SELECT reference_analysis_id, status, attempt_count FROM reference_analysis_dispatches WHERE reference_analysis_dispatch_id='" + dispatchId + "'")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getObject("reference_analysis_id", UUID.class)).isEqualTo(analysisId);
                    assertThat(result.getString("status")).isEqualTo("PENDING");
                    assertThat(result.getInt("attempt_count")).isZero();
                }
            }

            assertThatThrownBy(() -> {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("""
                            INSERT INTO reference_analysis_dispatches(
                                reference_analysis_dispatch_id,reference_analysis_id,user_id,idempotency_key,
                                request_hash,workflow_id,workflow_input,status,attempt_count,next_attempt_at,
                                created_at,updated_at)
                            VALUES ('%s','%s','%s','dispatch-key-2','hash-2','reference-analysis:%s-2',
                                '{}'::jsonb,'PENDING',0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                            """.formatted(UUID.randomUUID(), analysisId, userId, analysisId));
                }
            }).isInstanceOf(SQLException.class);

            validateReferenceAnalysisHibernateSchema();
        }
    }

    private void validateReferenceAnalysisHibernateSchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("reference-analysis-duration-validation");
        factory.setDataSource(dataSource);
        factory.setManagedTypes(PersistenceManagedTypes.of(
                ReferenceAnalysis.class.getName(), ReferenceCategory.class.getName()));
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        assertThat(factory.getObject()).isNotNull();
        factory.destroy();
    }
}
