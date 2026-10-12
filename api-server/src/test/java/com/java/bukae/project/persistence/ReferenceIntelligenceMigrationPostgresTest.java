package com.java.bukae.project.persistence;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class ReferenceIntelligenceMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void metadataUpdates_omitUnchangedJsonAndPreserveAuditingAndPayloadWrites() throws Exception {
        String schema = "dynamic_update_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
        }
        List<String> statements = new ArrayList<>();
        AtomicReference<LocalDateTime> auditTime = new AtomicReference<>(LocalDateTime.of(2026, 10, 12, 12, 0));
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(AuditingTestConfiguration.class);
            context.registerBean("testDateTimeProvider", DateTimeProvider.class,
                    () -> () -> Optional.of(auditTime.get()));
            context.registerBean("entityManagerFactory", LocalContainerEntityManagerFactoryBean.class, () -> {
                var factory = new LocalContainerEntityManagerFactoryBean();
                factory.setDataSource(new DriverManagerDataSource(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
                factory.setManagedTypes(PersistenceManagedTypes.of(ReferenceAnalysis.class.getName(),
                        CommonReferenceAnalysis.class.getName(), ReferenceCategory.class.getName(),
                        ReferenceAnalysisDispatch.class.getName(), CommonReferenceAnalysisDispatch.class.getName()));
                factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
                factory.setJpaPropertyMap(Map.of(
                        "hibernate.hbm2ddl.auto", "create-drop",
                        "hibernate.default_schema", schema,
                        "hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
                        "hibernate.session_factory.statement_inspector", (StatementInspector) sql -> {
                            statements.add(sql);
                            return sql;
                        }));
                return factory;
            });
            context.refresh();
            var factory = context.getBean(EntityManagerFactory.class);
            UUID userId = UUID.randomUUID();
            UUID sourceId = UUID.randomUUID();
            Map<String, Object> originalPayload = Map.of("analysis", "large retained result ".repeat(4096));
            List<Map<String, Object>> originalTimecodes = List.of(Map.of("startSec", 0, "endSec", 84));
            var reference = ReferenceAnalysis.create(userId, sourceId, "https://youtu.be/retained",
                    "YOUTUBE", "retained", "Retained title", "Original memo", "dynamic-reference", Set.of());
            reference.authorizeMetadata(new BigDecimal("84.123"), originalTimecodes);
            reference.complete(originalPayload);
            var common = CommonReferenceAnalysis.createReferenceIdeation(
                    userId, List.of(sourceId, UUID.randomUUID()), "dynamic-common");
            common.updateTitle("Retained common title");
            common.complete(originalPayload);
            Map<String, Object> originalWorkflowInput = Map.of("input", "large retained input ".repeat(4096));
            try (var entityManager = factory.createEntityManager()) {
                entityManager.getTransaction().begin();
                entityManager.persist(reference);
                entityManager.persist(common);
                var referenceDispatch = ReferenceAnalysisDispatch.pending(reference.getReferenceAnalysisId(), userId,
                        "dynamic-reference-dispatch", "reference-hash", "reference-workflow", originalWorkflowInput);
                var commonDispatch = CommonReferenceAnalysisDispatch.pending(common.getCommonAnalysisId(), userId,
                        "dynamic-common-dispatch", "common-hash", "common-workflow", originalWorkflowInput);
                entityManager.persist(referenceDispatch);
                entityManager.persist(commonDispatch);
                entityManager.getTransaction().commit();
                entityManager.clear();

                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                var managedReference = entityManager.find(ReferenceAnalysis.class, reference.getReferenceAnalysisId());
                var managedCommon = entityManager.find(CommonReferenceAnalysis.class, common.getCommonAnalysisId());
                statements.clear();
                managedReference.updateMemo("Edited reference memo");
                managedCommon.updateMemo("Edited common memo");
                entityManager.getTransaction().commit();
                assertThat(updateSet(statements, schema, "reference_analyses"))
                        .contains("memo=?", "updated_at=?")
                        .doesNotContain("result_payload", "timecodes", "source_id", "title", "status");
                assertThat(updateSet(statements, schema, "common_reference_analyses"))
                        .contains("memo=?", "updated_at=?")
                        .doesNotContain("result_payload", "source_ids", "title", "status");
                entityManager.clear();

                managedReference = entityManager.find(ReferenceAnalysis.class, reference.getReferenceAnalysisId());
                managedCommon = entityManager.find(CommonReferenceAnalysis.class, common.getCommonAnalysisId());
                assertThat(managedReference.getMemo()).isEqualTo("Edited reference memo");
                assertThat(managedCommon.getMemo()).isEqualTo("Edited common memo");

                assertThat(managedReference.getResultPayload()).isEqualTo(originalPayload);
                assertThat(managedCommon.getResultPayload()).isEqualTo(originalPayload);
                assertThat(managedReference.getTimecodes()).isEqualTo(originalTimecodes);
                assertThat(managedReference.getSourceId()).isEqualTo(sourceId);
                assertThat(managedCommon.getSourceIds()).isEqualTo(common.getSourceIds());
                assertThat(managedReference.getDurationSec()).isEqualByComparingTo("84.123");
                assertThat(managedReference.getTitle()).isEqualTo(reference.getTitle());
                assertThat(managedCommon.getTitle()).isEqualTo(common.getTitle());
                assertThat(managedReference.getStatus()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
                assertThat(managedCommon.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
                assertThat(managedReference.getContractVersion()).isEqualTo(reference.getContractVersion());
                assertThat(managedCommon.getContractVersion()).isEqualTo(common.getContractVersion());
                assertThat(managedReference.getCreatedAt()).isEqualTo(reference.getCreatedAt());
                assertThat(managedCommon.getCreatedAt()).isEqualTo(common.getCreatedAt());
                assertThat(managedReference.getUpdatedAt()).isEqualTo(auditTime.get());
                assertThat(managedCommon.getUpdatedAt()).isEqualTo(auditTime.get());

                Map<String, Object> replacementPayload = Map.of("analysis", "Replacement result");
                List<Map<String, Object>> replacementTimecodes = List.of(Map.of("startSec", 1, "endSec", 82));
                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                statements.clear();
                managedReference.authorizeMetadata(new BigDecimal("84.123"), replacementTimecodes);
                managedReference.complete(replacementPayload);
                managedCommon.complete(replacementPayload);
                entityManager.getTransaction().commit();
                assertThat(updateSet(statements, schema, "reference_analyses"))
                        .contains("result_payload=?", "timecodes=?", "updated_at=?");
                assertThat(updateSet(statements, schema, "common_reference_analyses"))
                        .contains("result_payload=?", "updated_at=?").doesNotContain("source_ids");
                entityManager.clear();
                managedReference = entityManager.find(ReferenceAnalysis.class, reference.getReferenceAnalysisId());
                managedCommon = entityManager.find(CommonReferenceAnalysis.class, common.getCommonAnalysisId());
                assertThat(managedReference.getResultPayload()).isEqualTo(replacementPayload);
                assertThat(managedCommon.getResultPayload()).isEqualTo(replacementPayload);
                assertThat(managedReference.getTimecodes()).isEqualTo(replacementTimecodes);
                assertThat(managedReference.getMemo()).isEqualTo("Edited reference memo");
                assertThat(managedCommon.getMemo()).isEqualTo("Edited common memo");

                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                var managedReferenceDispatch = entityManager.find(ReferenceAnalysisDispatch.class,
                        referenceDispatch.getDispatchId());
                var managedCommonDispatch = entityManager.find(CommonReferenceAnalysisDispatch.class,
                        commonDispatch.getDispatchId());
                statements.clear();
                managedReferenceDispatch.markDispatching(auditTime.get());
                managedCommonDispatch.markDispatching(auditTime.get());
                entityManager.getTransaction().commit();
                for (String table : List.of("reference_analysis_dispatches", "common_reference_analysis_dispatches")) {
                    assertThat(updateSet(statements, schema, table))
                            .contains("status=?", "attempt_count=?", "lease_expires_at=?", "updated_at=?")
                            .doesNotContain("workflow_input", "request_hash", "idempotency_key", "workflow_id");
                }
                entityManager.clear();
                managedReferenceDispatch = entityManager.find(ReferenceAnalysisDispatch.class,
                        referenceDispatch.getDispatchId());
                managedCommonDispatch = entityManager.find(CommonReferenceAnalysisDispatch.class,
                        commonDispatch.getDispatchId());
                assertThat(managedReferenceDispatch.getWorkflowInput()).isEqualTo(originalWorkflowInput);
                assertThat(managedCommonDispatch.getWorkflowInput()).isEqualTo(originalWorkflowInput);
                assertThat(managedReferenceDispatch.getAttemptCount()).isEqualTo(1);
                assertThat(managedCommonDispatch.getAttemptCount()).isEqualTo(1);
                assertThat(managedReferenceDispatch.getLeaseExpiresAt()).isEqualTo(auditTime.get().plusSeconds(60));
                assertThat(managedCommonDispatch.getLeaseExpiresAt()).isEqualTo(auditTime.get().plusSeconds(60));

                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                statements.clear();
                managedCommonDispatch.bindRunId("common-run");
                entityManager.getTransaction().commit();
                assertThat(updateSet(statements, schema, "common_reference_analysis_dispatches"))
                        .contains("last_run_id=?", "updated_at=?")
                        .doesNotContain("workflow_input", "status", "attempt_count", "lease_expires_at");

                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                statements.clear();
                managedReferenceDispatch.markDispatched("reference-run", auditTime.get());
                managedCommonDispatch.markDispatched("common-run", auditTime.get());
                entityManager.getTransaction().commit();
                assertThat(updateSet(statements, schema, "reference_analysis_dispatches"))
                        .contains("last_run_id=?", "dispatched_at=?", "lease_expires_at=?", "status=?", "updated_at=?")
                        .doesNotContain("workflow_input", "attempt_count");
                assertThat(updateSet(statements, schema, "common_reference_analysis_dispatches"))
                        .contains("dispatched_at=?", "lease_expires_at=?", "status=?", "updated_at=?")
                        .doesNotContain("workflow_input", "attempt_count", "last_run_id");

                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                statements.clear();
                managedReferenceDispatch.markFailed("retry failure", auditTime.get());
                managedCommonDispatch.markLeaseExpired(auditTime.get());
                entityManager.getTransaction().commit();
                for (String table : List.of("reference_analysis_dispatches", "common_reference_analysis_dispatches")) {
                    assertThat(updateSet(statements, schema, table))
                            .contains("status=?", "last_error=?", "next_attempt_at=?", "updated_at=?")
                            .doesNotContain("workflow_input", "request_hash", "idempotency_key", "workflow_id", "last_run_id");
                }
                entityManager.clear();
                managedReferenceDispatch = entityManager.find(ReferenceAnalysisDispatch.class,
                        referenceDispatch.getDispatchId());
                managedCommonDispatch = entityManager.find(CommonReferenceAnalysisDispatch.class,
                        commonDispatch.getDispatchId());
                assertThat(managedReferenceDispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.FAILED);
                assertThat(managedCommonDispatch.getStatus()).isEqualTo(CommonReferenceAnalysisDispatchStatus.FAILED);
                assertThat(managedReferenceDispatch.getLastRunId()).isEqualTo("reference-run");
                assertThat(managedCommonDispatch.getLastRunId()).isEqualTo("common-run");
                assertThat(managedReferenceDispatch.getRequestHash()).isEqualTo("reference-hash");
                assertThat(managedCommonDispatch.getRequestHash()).isEqualTo("common-hash");
                assertThat(managedReferenceDispatch.getIdempotencyKey()).isEqualTo("dynamic-reference-dispatch");
                assertThat(managedCommonDispatch.getIdempotencyKey()).isEqualTo("dynamic-common-dispatch");
                assertThat(managedReferenceDispatch.getWorkflowInput()).isEqualTo(originalWorkflowInput);
                assertThat(managedCommonDispatch.getWorkflowInput()).isEqualTo(originalWorkflowInput);
                assertThat(managedReferenceDispatch.getCreatedAt()).isEqualTo(referenceDispatch.getCreatedAt());
                assertThat(managedCommonDispatch.getCreatedAt()).isEqualTo(commonDispatch.getCreatedAt());
                assertThat(managedReferenceDispatch.getUpdatedAt()).isEqualTo(auditTime.get());
                assertThat(managedCommonDispatch.getUpdatedAt()).isEqualTo(auditTime.get());

                auditTime.set(auditTime.get().plusMinutes(1));
                entityManager.getTransaction().begin();
                statements.clear();
                managedReferenceDispatch.getWorkflowInput().put("input", "Replacement workflow input");
                managedCommonDispatch.getWorkflowInput().put("input", "Replacement workflow input");
                entityManager.getTransaction().commit();
                for (String table : List.of("reference_analysis_dispatches", "common_reference_analysis_dispatches")) {
                    assertThat(updateSet(statements, schema, table))
                            .contains("workflow_input=?", "updated_at=?").doesNotContain("status", "last_run_id");
                }
                entityManager.clear();
                assertThat(entityManager.find(ReferenceAnalysisDispatch.class, referenceDispatch.getDispatchId())
                        .getWorkflowInput()).isEqualTo(Map.of("input", "Replacement workflow input"));
                assertThat(entityManager.find(CommonReferenceAnalysisDispatch.class, commonDispatch.getDispatchId())
                        .getWorkflowInput()).isEqualTo(Map.of("input", "Replacement workflow input"));
            }
        }
    }

    private static String updateSet(List<String> statements, String schema, String table) {
        List<String> updates = statements.stream()
                .filter(sql -> sql.startsWith("update " + schema + "." + table + " set "))
                .toList();
        assertThat(updates).hasSize(1);
        String sql = updates.getFirst();
        return sql.substring(sql.indexOf(" set ") + 5, sql.indexOf(" where "));
    }

    @TestConfiguration
    @EnableJpaAuditing(dateTimeProviderRef = "testDateTimeProvider")
    static class AuditingTestConfiguration {
    }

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
