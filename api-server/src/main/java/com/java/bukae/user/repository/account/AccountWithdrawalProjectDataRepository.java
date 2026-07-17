package com.java.bukae.user.repository.account;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Fixed, audited SQL boundary for post-withdrawal project cleanup.
 * Table names are constants; callers can provide IDs only.
 */
@Repository
public class AccountWithdrawalProjectDataRepository {

    private static final int PROJECT_DELETE_ID_BATCH_SIZE = 500;

    private static final List<String> PROJECT_DELETE_ORDER = List.of(
            "project_workflow_outbox",
            "project_runtime_callback_receipts",
            "project_command_reservations",
            "generation_views",
            "generated_artifacts",
            "benchmark_analysis_views",
            "benchmark_transcript_unit_traces",
            "planning_messages",
            "planning_views",
            "brief_views",
            "benchmark_analyses",
            "benchmark_submissions",
            "generation_requests",
            "brief_versions",
            "planning_sessions",
            "product_fact_sheets",
            "intake_submissions",
            "reference_template_preparations",
            "project_views",
            "project_events",
            "projects"
    );

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public AccountWithdrawalProjectDataRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void anonymizeRetainedTelemetry(UUID userId, List<UUID> projectIds) {
        Objects.requireNonNull(userId, "userId");
        if (projectIds == null || projectIds.isEmpty()) {
            anonymizeTelemetryChunk(userId, List.of());
            return;
        }
        for (int offset = 0; offset < projectIds.size(); offset += PROJECT_DELETE_ID_BATCH_SIZE) {
            anonymizeTelemetryChunk(userId,
                    projectIds.subList(offset, Math.min(offset + PROJECT_DELETE_ID_BATCH_SIZE, projectIds.size())));
        }
    }

    private void anonymizeTelemetryChunk(UUID userId, List<UUID> projectIds) {
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        boolean hasProjects = !projectIds.isEmpty();
        if (hasProjects) {
            params.addValue("projectIds", projectIds);
        }
        String projectPredicate = hasProjects ? " OR project_id IN (:projectIds)" : "";
        String auditProjectPredicate = hasProjects ? " OR project_id IN (:projectIds)" : "";

        jdbcTemplate.update("""
                UPDATE public.ai_observability_events
                   SET user_id = NULL,
                       project_id = NULL,
                       idempotency_key = 'withdrawn:' || ai_event_id::text,
                       workflow_id = NULL,
                       workflow_run_id = NULL,
                       artifact_storage_key = NULL,
                       artifact_checksum = NULL,
                       failure_reason = NULL,
                       payload_summary = '{}'::jsonb,
                       privacy_classification = 'INTERNAL_OPERATIONAL',
                       redaction_status = 'REDACTED'
                 WHERE user_id = :userId%s
                """.formatted(projectPredicate), params);

        jdbcTemplate.update("""
                UPDATE public.audit_events
                   SET actor_user_id = NULL,
                       target_user_id = NULL,
                       project_id = NULL,
                       trace_id = NULL,
                       ip_hash = NULL,
                       user_agent_hash = NULL,
                       properties = '{}'::jsonb
                 WHERE actor_user_id = :userId
                    OR target_user_id = :userId%s
                """.formatted(auditProjectPredicate), params);

        jdbcTemplate.update("""
                UPDATE public.product_events
                   SET user_id = NULL,
                       project_id = NULL,
                       session_id = NULL,
                       trace_id = NULL,
                       page_path = NULL,
                       properties = '{}'::jsonb,
                       privacy_classification = 'INTERNAL_OPERATIONAL',
                       redaction_status = 'REDACTED'
                 WHERE user_id = :userId%s
                """.formatted(projectPredicate), params);
    }

    public void deleteProjectData(UUID userId, List<UUID> projectIds) {
        Objects.requireNonNull(userId, "userId");
        if (projectIds == null || projectIds.isEmpty()) {
            MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
            jdbcTemplate.update("DELETE FROM public.project_command_reservations WHERE user_id = :userId", params);
            jdbcTemplate.update("DELETE FROM public.project_views WHERE user_id = :userId", params);
            return;
        }
        for (int offset = 0; offset < projectIds.size(); offset += PROJECT_DELETE_ID_BATCH_SIZE) {
            List<UUID> chunk = projectIds.subList(offset, Math.min(offset + PROJECT_DELETE_ID_BATCH_SIZE, projectIds.size()));
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("userId", userId)
                    .addValue("projectIds", chunk);
            for (String table : PROJECT_DELETE_ORDER) {
                jdbcTemplate.update(deleteSql(table), params);
            }
        }
    }

    private String deleteSql(String table) {
        if ("projects".equals(table)) {
            return "DELETE FROM public.projects WHERE user_id = :userId AND project_id IN (:projectIds)";
        }
        if ("project_command_reservations".equals(table) || "project_views".equals(table)) {
            return "DELETE FROM public." + table
                    + " WHERE project_id IN (:projectIds) OR user_id = :userId";
        }
        return "DELETE FROM public." + table + " WHERE project_id IN (:projectIds)";
    }
}
