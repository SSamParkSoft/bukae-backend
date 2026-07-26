package com.java.bukae.project.schema;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class ProjectRetentionMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.execute("DROP SCHEMA IF EXISTS storage CASCADE");
        jdbc.execute("CREATE SCHEMA storage");
        jdbc.execute("DROP TABLE IF EXISTS public.subscriptions, public.generation_views, "
                + "public.generation_requests, public.benchmark_analyses, "
                + "public.benchmark_submissions, public.projects CASCADE");
        jdbc.execute("""
                CREATE TABLE public.projects (
                    project_id uuid PRIMARY KEY,
                    user_id uuid NOT NULL,
                    status varchar(50) NOT NULL
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.benchmark_submissions (
                    benchmark_submission_id uuid PRIMARY KEY,
                    project_id uuid NOT NULL,
                    platform_type varchar(50)
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.benchmark_analyses (
                    benchmark_analysis_id uuid PRIMARY KEY,
                    project_id uuid NOT NULL,
                    benchmark_submission_id uuid,
                    status varchar(50) NOT NULL,
                    benchmark_profile jsonb NOT NULL DEFAULT '{}'::jsonb,
                    benchmark_dna jsonb NOT NULL DEFAULT '{}'::jsonb,
                    risk_report jsonb NOT NULL DEFAULT '{}'::jsonb,
                    analysis_raw_payload jsonb,
                    completed_at timestamp without time zone
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.generation_requests (
                    generation_request_id uuid PRIMARY KEY,
                    project_id uuid NOT NULL,
                    benchmark_analysis_id uuid,
                    status varchar(50) NOT NULL,
                    completed_at timestamp without time zone
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.generation_views (
                    project_id uuid PRIMARY KEY,
                    generation_request_id uuid,
                    generation_status varchar(50)
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.subscriptions (
                    subscription_id uuid PRIMARY KEY,
                    user_id uuid NOT NULL,
                    product_code varchar(30) NOT NULL,
                    service_start_at timestamp without time zone NOT NULL,
                    service_end_at timestamp without time zone NOT NULL
                )
                """);
        jdbc.execute("""
                CREATE TABLE storage.objects (
                    id uuid PRIMARY KEY,
                    bucket_id varchar(100) NOT NULL,
                    name text NOT NULL,
                    created_at timestamp,
                    updated_at timestamp,
                    metadata jsonb
                )
                """);
    }

    @Test
    void backfill_shouldUseFinalGenerationAnalysisInsteadOfNewestUnusedAnalysis() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention.sql");

        assertThat(jdbc.queryForObject("""
                SELECT column_default
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'projects'
                  AND column_name = 'retention_purge_attempts'
                """, String.class)).contains("0");

        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID usedAnalysisId = UUID.randomUUID();
        UUID newerUnusedAnalysisId = UUID.randomUUID();
        UUID usedSubmissionId = UUID.randomUUID();
        UUID unusedSubmissionId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID olderGenerationRequestId = UUID.randomUUID();
        LocalDateTime usedCompletedAt = LocalDateTime.of(2026, 7, 1, 10, 0);

        jdbc.update("INSERT INTO projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')",
                projectId, userId);
        assertThat(jdbc.queryForObject(
                "SELECT retention_purge_attempts FROM projects WHERE project_id = ?", Integer.class, projectId))
                .isEqualTo(0);
        UUID purgedProjectId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO projects(
                    project_id, user_id, status, retention_status, retention_plan,
                    retention_started_at, retention_expires_at)
                VALUES (?, ?, 'COMPLETED', 'PURGED', 'BETA', ?, ?)
                """, purgedProjectId, UUID.randomUUID(),
                Timestamp.valueOf(usedCompletedAt), Timestamp.valueOf(usedCompletedAt.plusDays(30)));
        jdbc.update("INSERT INTO benchmark_submissions(benchmark_submission_id, project_id, platform_type) VALUES (?, ?, ?)",
                usedSubmissionId, projectId, "YOUTUBE");
        jdbc.update("INSERT INTO benchmark_submissions(benchmark_submission_id, project_id, platform_type) VALUES (?, ?, ?)",
                unusedSubmissionId, projectId, "INSTAGRAM");
        jdbc.update("""
                INSERT INTO benchmark_analyses(
                    benchmark_analysis_id, project_id, benchmark_submission_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, usedAnalysisId, projectId, usedSubmissionId, Timestamp.valueOf(usedCompletedAt));
        jdbc.update("""
                INSERT INTO benchmark_analyses(
                    benchmark_analysis_id, project_id, benchmark_submission_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, newerUnusedAnalysisId, projectId, unusedSubmissionId,
                Timestamp.valueOf(usedCompletedAt.plusDays(10)));
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, benchmark_analysis_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, olderGenerationRequestId, projectId, newerUnusedAnalysisId,
                Timestamp.valueOf(usedCompletedAt.minusDays(1)));
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, benchmark_analysis_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, generationRequestId, projectId, usedAnalysisId,
                Timestamp.valueOf(usedCompletedAt));
        jdbc.update("""
                INSERT INTO generation_views(project_id, generation_request_id, generation_status)
                VALUES (?, ?, 'COMPLETED')
                """, projectId, generationRequestId);
        jdbc.update("""
                INSERT INTO subscriptions(
                    subscription_id, user_id, product_code, service_start_at, service_end_at)
                VALUES (?, ?, 'PRO_MONTHLY', ?, ?)
                """, UUID.randomUUID(), userId,
                Timestamp.valueOf(usedCompletedAt.minusDays(1)),
                Timestamp.valueOf(usedCompletedAt.plusDays(1)));

        executeSql("2026-07-26-project-retention-backfill.sql");

        var snapshot = jdbc.queryForMap("""
                SELECT retention_analysis_id, retention_plan, retention_started_at, retention_expires_at
                FROM projects WHERE project_id = ?
                """, projectId);
        assertThat(snapshot.get("retention_analysis_id")).isEqualTo(usedAnalysisId);
        assertThat(snapshot.get("retention_plan")).isEqualTo("PRO");
        assertThat(snapshot.get("retention_started_at")).isEqualTo(Timestamp.valueOf(usedCompletedAt));
        assertThat(snapshot.get("retention_expires_at")).isEqualTo(Timestamp.valueOf(usedCompletedAt.plusDays(60)));

        executeSql("2026-07-26-project-retention-backfill.sql");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM projects WHERE retention_analysis_id = ?", Integer.class, usedAnalysisId))
                .isEqualTo(1);
    }

    @Test
    void backfill_shouldAbortAllRowsWhenOneCompletedProjectHasUnsupportedPlatform() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        UUID validProjectId = seedCompletedProject("YOUTUBE", true);
        UUID invalidProjectId = seedCompletedProject("FIXTURE", true);

        var result = executeSqlResult("2026-07-26-project-retention-backfill.sql");

        assertThat(result.getExitCode()).isNotZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM projects WHERE project_id IN (?, ?) AND retention_analysis_id IS NULL",
                Integer.class, validProjectId, invalidProjectId)).isEqualTo(2);
    }

    @Test
    void backfill_shouldAbortAllRowsWhenOneCompletedAnalysisHasNoCompletedAt() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        UUID validProjectId = seedCompletedProject("YOUTUBE", true);
        UUID invalidProjectId = seedCompletedProject("TIKTOK", false);

        var result = executeSqlResult("2026-07-26-project-retention-backfill.sql");

        assertThat(result.getExitCode()).isNotZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM projects WHERE project_id IN (?, ?) AND retention_analysis_id IS NULL",
                Integer.class, validProjectId, invalidProjectId)).isEqualTo(2);
    }

    @Test
    void v2Backfill_shouldUseExactGenerationCompletedAtAndExplicitPlatform() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");
        executeSql("2026-07-26-project-retention-v2.sql");

        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        LocalDateTime generationCompletedAt = LocalDateTime.of(2026, 7, 26, 12, 0);
        jdbc.update("INSERT INTO projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')",
                projectId, userId);
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, status, completed_at, platform_type)
                VALUES (?, ?, 'COMPLETED', ?, 'YOUTUBE')
                """, generationRequestId, projectId, Timestamp.valueOf(generationCompletedAt));
        jdbc.update("""
                INSERT INTO generation_views(project_id, generation_request_id, generation_status)
                VALUES (?, ?, 'COMPLETED')
                """, projectId, generationRequestId);

        executeSql("2026-07-26-project-retention-v2-backfill.sql");
        executeSql("2026-07-26-project-retention-v2-backfill.sql");

        var snapshot = jdbc.queryForMap("""
                SELECT retention_source_generation_request_id, platform_type,
                       retention_platform_type, retention_started_at,
                       retention_plan, retention_expires_at, retention_status
                FROM projects WHERE project_id = ?
                """, projectId);
        assertThat(snapshot.get("retention_source_generation_request_id")).isEqualTo(generationRequestId);
        assertThat(snapshot.get("platform_type")).isEqualTo("YOUTUBE");
        assertThat(snapshot.get("retention_platform_type")).isEqualTo("YOUTUBE");
        assertThat(snapshot.get("retention_started_at")).isEqualTo(Timestamp.valueOf(generationCompletedAt));
        assertThat(snapshot.get("retention_plan")).isEqualTo("BETA");
        assertThat(snapshot.get("retention_expires_at")).isEqualTo(Timestamp.valueOf(generationCompletedAt.plusDays(30)));
        assertThat(snapshot.get("retention_status")).isEqualTo("ACTIVE");
    }

    @Test
    void v2Backfill_shouldMarkMissingPlatformAsLegacyExemptWithoutInference() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");

        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        LocalDateTime generationCompletedAt = LocalDateTime.of(2026, 7, 26, 12, 0);
        jdbc.update("INSERT INTO projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')",
                projectId, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, status, completed_at)
                VALUES (?, ?, 'COMPLETED', ?)
                """, generationRequestId, projectId, Timestamp.valueOf(generationCompletedAt));
        jdbc.update("""
                INSERT INTO generation_views(project_id, generation_request_id, generation_status)
                VALUES (?, ?, 'COMPLETED')
                """, projectId, generationRequestId);

        executeSql("2026-07-26-project-retention-v2-backfill.sql");

        var snapshot = jdbc.queryForMap("""
                SELECT retention_source_generation_request_id, platform_type,
                       retention_platform_type, retention_started_at,
                       retention_plan, retention_expires_at, retention_status
                FROM projects WHERE project_id = ?
                """, projectId);
        assertThat(snapshot.get("retention_source_generation_request_id")).isEqualTo(generationRequestId);
        assertThat(snapshot.get("platform_type")).isNull();
        assertThat(snapshot.get("retention_platform_type")).isNull();
        assertThat(snapshot.get("retention_started_at")).isEqualTo(Timestamp.valueOf(generationCompletedAt));
        assertThat(snapshot.get("retention_plan")).isNull();
        assertThat(snapshot.get("retention_expires_at")).isNull();
        assertThat(snapshot.get("retention_status")).isEqualTo("LEGACY_EXEMPT");
    }

    @Test
    void v2Backfill_shouldAbortUnsupportedExactLinkedPlatform() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");

        UUID projectId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 26, 12, 0);
        jdbc.update("INSERT INTO projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')",
                projectId, UUID.randomUUID());
        jdbc.update("INSERT INTO benchmark_submissions(benchmark_submission_id, project_id, platform_type) VALUES (?, ?, 'FIXTURE')",
                submissionId, projectId);
        jdbc.update("""
                INSERT INTO benchmark_analyses(
                    benchmark_analysis_id, project_id, benchmark_submission_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, analysisId, projectId, submissionId, Timestamp.valueOf(completedAt));
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, benchmark_analysis_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, generationRequestId, projectId, analysisId, Timestamp.valueOf(completedAt));
        jdbc.update("""
                INSERT INTO generation_views(project_id, generation_request_id, generation_status)
                VALUES (?, ?, 'COMPLETED')
                """, projectId, generationRequestId);

        var result = executeSqlResult("2026-07-26-project-retention-v2-backfill.sql");
        assertThat(result.getExitCode()).isNotZero();
        assertThat(jdbc.queryForObject(
                "SELECT retention_source_generation_request_id FROM projects WHERE project_id = ?",
                UUID.class, projectId)).isNull();
    }

    @Test
    void v3Backfill_shouldRunAsOneQueryEditorStatementAndRemainIdempotent() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");

        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 26, 12, 0);
        jdbc.update("INSERT INTO projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')",
                projectId, userId);
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, status, completed_at, platform_type)
                VALUES (?, ?, 'COMPLETED', ?, 'INSTAGRAM')
                """, generationRequestId, projectId, Timestamp.valueOf(completedAt));
        jdbc.update("""
                INSERT INTO generation_views(project_id, generation_request_id, generation_status)
                VALUES (?, ?, 'COMPLETED')
                """, projectId, generationRequestId);

        executeSqlAsSingleStatement("2026-07-26-project-retention-v3-backfill.sql");
        executeSqlAsSingleStatement("2026-07-26-project-retention-v3-backfill.sql");

        var snapshot = jdbc.queryForMap("""
                SELECT retention_source_generation_request_id, retention_platform_type,
                       retention_started_at, retention_status
                FROM projects WHERE project_id = ?
                """, projectId);
        assertThat(snapshot.get("retention_source_generation_request_id")).isEqualTo(generationRequestId);
        assertThat(snapshot.get("retention_platform_type")).isEqualTo("INSTAGRAM");
        assertThat(snapshot.get("retention_started_at")).isEqualTo(Timestamp.valueOf(completedAt));
        assertThat(snapshot.get("retention_status")).isEqualTo("ACTIVE");
    }

    @Test
    void v3Backfill_shouldRollbackAsOneQueryEditorStatementWhenValidationFails() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");
        UUID validProjectId = seedCompletedProject("YOUTUBE", true);
        UUID invalidProjectId = seedCompletedProject("FIXTURE", true);

        var result = executeSqlAsSingleStatement("2026-07-26-project-retention-v3-backfill.sql");

        assertThat(result.getExitCode()).isNotZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*)
                FROM projects
                WHERE project_id IN (?, ?)
                  AND retention_source_generation_request_id IS NULL
                """, Integer.class, validProjectId, invalidProjectId)).isEqualTo(2);
    }

    @Test
    void v4DisplayBackfill_shouldCaptureDynamicMissingSetAndRemainIdempotent() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");
        executeSql("2026-07-26-project-retention-v4-display.sql");
        executeSql("2026-07-26-project-retention-v4-display.sql");

        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 26, 12, 0);
        String thumbnailKey = "users/" + userId + "/projects/" + projectId + "/benchmark/thumbnail.jpg";
        jdbc.update("""
                INSERT INTO projects(
                    project_id, user_id, status, platform_type,
                    retention_source_generation_request_id, retention_platform_type,
                    retention_plan, retention_started_at, retention_expires_at, retention_status)
                VALUES (?, ?, 'COMPLETED', 'YOUTUBE', ?, 'YOUTUBE', 'BETA', ?, ?, 'ACTIVE')
                """, projectId, userId, generationRequestId,
                Timestamp.valueOf(completedAt), Timestamp.valueOf(completedAt.plusDays(30)));
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, benchmark_analysis_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, generationRequestId, projectId, analysisId, Timestamp.valueOf(completedAt));
        jdbc.update("""
                INSERT INTO benchmark_analyses(
                    benchmark_analysis_id, project_id, status, benchmark_profile,
                    benchmark_dna, risk_report, analysis_raw_payload, completed_at)
                VALUES (?, ?, 'COMPLETED', '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, ?::jsonb, ?)
                """, analysisId, projectId,
                "{\"normalized_analysis_tabs\":{\"thumbnail\":{\"mainText\":\"  원본   대표 문구 \",\"storageKey\":\"" + thumbnailKey + "\"}}}",
                Timestamp.valueOf(completedAt));
        jdbc.update("""
                INSERT INTO storage.objects(id, bucket_id, name)
                VALUES (?, 'bukae-project-artifacts', ?)
                """, UUID.randomUUID(), thumbnailKey);

        UUID missingProjectId = UUID.randomUUID();
        UUID missingUserId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO projects(
                    project_id, user_id, status, platform_type,
                    retention_source_generation_request_id, retention_platform_type,
                    retention_plan, retention_started_at, retention_expires_at, retention_status)
                VALUES (?, ?, 'COMPLETED', 'INSTAGRAM', ?, 'INSTAGRAM', 'BETA', ?, ?, 'ACTIVE')
                """, missingProjectId, missingUserId, UUID.randomUUID(),
                Timestamp.valueOf(completedAt), Timestamp.valueOf(completedAt.plusDays(30)));

        executeSqlAsSingleStatement("2026-07-26-project-retention-v4-display-backfill.sql");
        executeSqlAsSingleStatement("2026-07-26-project-retention-v4-display-backfill.sql");

        var snapshot = jdbc.queryForMap("""
                SELECT retention_display_main_text, retention_display_thumbnail_storage_key
                FROM projects WHERE project_id = ?
                """, projectId);
        assertThat(snapshot.get("retention_display_main_text")).isEqualTo("원본 대표 문구");
        assertThat(snapshot.get("retention_display_thumbnail_storage_key")).isEqualTo(thumbnailKey);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM projects
                WHERE project_id = ?
                  AND retention_display_main_text IS NULL
                  AND retention_display_thumbnail_storage_key IS NULL
                """, Integer.class, missingProjectId)).isEqualTo(1);
    }

    @Test
    void v4DisplayMigration_shouldRejectDisplayResidueOnLegacyAndPurgedRows() throws Exception {
        executeSql("2026-07-26-project-retention.sql");
        executeSql("2026-07-26-project-retention-v2.sql");
        executeSql("2026-07-26-project-retention-v4-display.sql");
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 26, 12, 0);
        jdbc.update("""
                INSERT INTO projects(
                    project_id, user_id, status, retention_source_generation_request_id,
                    retention_started_at, retention_status)
                VALUES (?, ?, 'COMPLETED', ?, ?, 'LEGACY_EXEMPT')
                """, projectId, userId, generationRequestId, Timestamp.valueOf(completedAt));

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE projects SET retention_display_main_text = 'residue' WHERE project_id = ?",
                projectId)).isInstanceOf(Exception.class);
    }

    private UUID seedCompletedProject(String platform, boolean completedAtPresent) {
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        jdbc.update("INSERT INTO projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')",
                projectId, userId);
        jdbc.update("INSERT INTO benchmark_submissions(benchmark_submission_id, project_id, platform_type) VALUES (?, ?, ?)",
                submissionId, projectId, platform);
        jdbc.update("""
                INSERT INTO benchmark_analyses(
                    benchmark_analysis_id, project_id, benchmark_submission_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, analysisId, projectId, submissionId,
                completedAtPresent ? Timestamp.valueOf(LocalDateTime.of(2026, 7, 1, 10, 0)) : null);
        jdbc.update("""
                INSERT INTO generation_requests(
                    generation_request_id, project_id, benchmark_analysis_id, status, completed_at)
                VALUES (?, ?, ?, 'COMPLETED', ?)
                """, generationRequestId, projectId, analysisId,
                completedAtPresent ? Timestamp.valueOf(LocalDateTime.of(2026, 7, 1, 10, 0)) : null);
        jdbc.update("""
                INSERT INTO generation_views(project_id, generation_request_id, generation_status)
                VALUES (?, ?, 'COMPLETED')
                """, projectId, generationRequestId);
        return projectId;
    }

    private void executeSql(String fileName) throws Exception {
        var result = executeSqlResult(fileName);
        assertThat(result.getExitCode())
                .withFailMessage("%s: %s", fileName, result.getStderr())
                .isZero();
    }

    private org.testcontainers.containers.Container.ExecResult executeSqlResult(String fileName) throws Exception {
        Path hostFile = Path.of(System.getProperty("user.dir"), "..", "ops", "database", fileName).normalize();
        String containerFile = "/tmp/" + fileName;
        POSTGRES.copyFileToContainer(
                org.testcontainers.utility.MountableFile.forHostPath(hostFile), containerFile);
        return POSTGRES.execInContainer(
                "psql",
                "--username", POSTGRES.getUsername(),
                "--dbname", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1",
                "--file", containerFile);
    }

    private org.testcontainers.containers.Container.ExecResult executeSqlAsSingleStatement(String fileName)
            throws Exception {
        Path hostFile = Path.of(System.getProperty("user.dir"), "..", "ops", "database", fileName).normalize();
        String sql = Files.readString(hostFile);
        return POSTGRES.execInContainer(
                "psql",
                "--username", POSTGRES.getUsername(),
                "--dbname", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1",
                "--command", sql);
    }
}
