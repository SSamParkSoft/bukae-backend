package com.java.bukae.user.repository.account;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountWithdrawalProjectDataPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private final List<String> projectTables = List.of(
            "project_workflow_outbox", "project_runtime_callback_receipts", "project_command_reservations",
            "generation_views", "generated_artifacts", "benchmark_analysis_views", "benchmark_transcript_unit_traces",
            "planning_messages", "planning_views", "brief_views", "benchmark_analyses", "benchmark_submissions",
            "generation_requests", "brief_versions", "planning_sessions", "product_fact_sheets", "intake_submissions",
            "reference_template_preparations", "project_views", "project_events", "projects");

    @Test
    void anonymizeThenDelete_removesOwnedGraphAndPreservesUnrelatedAndBillingOutsideBoundary() {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        AccountWithdrawalProjectDataRepository repository = new AccountWithdrawalProjectDataRepository(named);
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID otherProjectId = UUID.randomUUID();
        createFixture(jdbc);

        for (String table : projectTables) {
            if (table.equals("projects")) {
                jdbc.update("INSERT INTO public.projects(project_id,user_id) VALUES (?,?)", projectId, userId);
                jdbc.update("INSERT INTO public.projects(project_id,user_id) VALUES (?,?)", otherProjectId, otherUserId);
            } else if (table.equals("project_command_reservations") || table.equals("project_views")) {
                jdbc.update("INSERT INTO public." + table + "(project_id,user_id) VALUES (?,?)", projectId, userId);
                jdbc.update("INSERT INTO public." + table + "(project_id,user_id) VALUES (?,?)", otherProjectId, otherUserId);
            } else {
                jdbc.update("INSERT INTO public." + table + "(project_id) VALUES (?)", projectId);
                jdbc.update("INSERT INTO public." + table + "(project_id) VALUES (?)", otherProjectId);
            }
        }
        jdbc.update("INSERT INTO public.ai_observability_events(ai_event_id,idempotency_key,user_id,project_id,payload_summary,privacy_classification,redaction_status) VALUES (?,?,?,?,'{\"secret\":true}'::jsonb,'USER_BEHAVIOR','REDACTED')",
                UUID.randomUUID(), "old-ai", userId, projectId);
        jdbc.update("INSERT INTO public.audit_events(audit_event_id,actor_user_id,target_user_id,project_id,properties) VALUES (?,?,?,?, '{}'::jsonb)",
                UUID.randomUUID(), userId, userId, projectId);
        jdbc.update("INSERT INTO public.product_events(product_event_id,user_id,project_id,properties,privacy_classification,redaction_status) VALUES (?,?,?,'{\"secret\":true}'::jsonb,'USER_BEHAVIOR','REDACTED')",
                UUID.randomUUID(), userId, projectId);
        jdbc.execute("CREATE TABLE public.payment_transactions(id uuid PRIMARY KEY, user_id uuid)");
        jdbc.update("INSERT INTO public.payment_transactions(id,user_id) VALUES (?,?)", UUID.randomUUID(), userId);

        repository.anonymizeRetainedTelemetry(userId, List.of(projectId));
        repository.deleteProjectData(userId, List.of(projectId));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.projects WHERE project_id = ?", Integer.class, projectId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.projects WHERE project_id = ?", Integer.class, otherProjectId)).isEqualTo(1);
        for (String table : projectTables) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM public." + table + " WHERE project_id = ?", Integer.class, projectId))
                    .as(table).isZero();
        }
        Map<String, Object> ai = jdbc.queryForMap("SELECT user_id,project_id,workflow_id,artifact_storage_key,payload_summary,privacy_classification,redaction_status FROM public.ai_observability_events");
        assertThat(ai.get("user_id")).isNull();
        assertThat(ai.get("project_id")).isNull();
        assertThat(ai.get("payload_summary").toString()).contains("{}");
        assertThat(ai.get("privacy_classification")).isEqualTo("INTERNAL_OPERATIONAL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.payment_transactions WHERE user_id = ?", Integer.class, userId)).isEqualTo(1);
    }

    private void createFixture(JdbcTemplate jdbc) {
        for (String table : projectTables) {
            if (table.equals("projects")) {
                jdbc.execute("CREATE TABLE public.projects(project_id uuid PRIMARY KEY,user_id uuid NOT NULL)");
            } else if (table.equals("project_command_reservations") || table.equals("project_views")) {
                jdbc.execute("CREATE TABLE public." + table + "(project_id uuid NOT NULL,user_id uuid NOT NULL)");
            } else {
                jdbc.execute("CREATE TABLE public." + table + "(project_id uuid NOT NULL)");
            }
        }
        jdbc.execute("CREATE TABLE public.ai_observability_events(ai_event_id uuid PRIMARY KEY,idempotency_key varchar NOT NULL UNIQUE,user_id uuid,project_id uuid,workflow_id varchar,workflow_run_id varchar,artifact_storage_key text,artifact_checksum varchar,failure_reason text,payload_summary jsonb NOT NULL,privacy_classification varchar NOT NULL,redaction_status varchar NOT NULL)");
        jdbc.execute("CREATE TABLE public.audit_events(audit_event_id uuid PRIMARY KEY,actor_user_id uuid,target_user_id uuid,project_id uuid,trace_id varchar,ip_hash varchar,user_agent_hash varchar,properties jsonb NOT NULL)");
        jdbc.execute("CREATE TABLE public.product_events(product_event_id uuid PRIMARY KEY,user_id uuid,project_id uuid,session_id varchar,trace_id varchar,page_path varchar,properties jsonb NOT NULL,privacy_classification varchar NOT NULL,redaction_status varchar NOT NULL)");
    }
}
