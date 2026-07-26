package com.java.bukae.project.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Fixed SQL boundary for deleting project-owned data while retaining the project tombstone.
 */
@Repository
public class ProjectRetentionPurgeDataRepository {

    private static final List<String> PROJECT_CHILD_TABLES = List.of(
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
            "ai_observability_events",
            "audit_events",
            "product_events"
    );

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ProjectRetentionPurgeDataRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void deleteProjectChildren(UUID projectId) {
        MapSqlParameterSource parameters = new MapSqlParameterSource("projectId", projectId);
        for (String table : PROJECT_CHILD_TABLES) {
            jdbcTemplate.update("DELETE FROM public." + table + " WHERE project_id = :projectId", parameters);
        }
    }
}
