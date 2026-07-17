package com.java.bukae.project.schema;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "app.schema.reference-template-compatibility",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReferenceTemplateSchemaCompatibilityRunner implements ApplicationRunner {

    private static final String OUTBOX_SIGNAL_CONSTRAINT = "chk_project_workflow_outbox_signal_type";

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!isPostgres()) {
            return;
        }

        ensureReferenceTemplatePreparationTable();
        ensureBenchmarkTranscriptUnitTraceTable();
        ensureGenerationRequestColumns();
        refreshOutboxSignalTypeConstraint();
    }

    private boolean isPostgres() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            return "PostgreSQL".equalsIgnoreCase(connection.getMetaData().getDatabaseProductName());
        }
    }

    private void ensureReferenceTemplatePreparationTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS reference_template_preparations (
                    preparation_id uuid PRIMARY KEY,
                    project_id uuid NOT NULL,
                    benchmark_analysis_id uuid NOT NULL,
                    status varchar(50) NOT NULL,
                    request_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
                    result_payload jsonb,
                    started_at timestamp(6),
                    completed_at timestamp(6),
                    failed_at timestamp(6),
                    last_error_code varchar(100),
                    last_error_message text,
                    created_at timestamp(6) NOT NULL DEFAULT now(),
                    updated_at timestamp(6) NOT NULL DEFAULT now()
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_ref_template_preps_project_id ON reference_template_preparations (project_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_ref_template_preps_benchmark_analysis_id ON reference_template_preparations (benchmark_analysis_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_ref_template_preps_status ON reference_template_preparations (status)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_ref_template_preps_created_at ON reference_template_preparations (created_at)");
    }

    private void ensureBenchmarkTranscriptUnitTraceTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS benchmark_transcript_unit_traces (
                    benchmark_transcript_unit_trace_id uuid PRIMARY KEY,
                    benchmark_analysis_id uuid NOT NULL,
                    project_id uuid NOT NULL,
                    benchmark_submission_id uuid,
                    trace_version varchar(80),
                    route varchar(80),
                    primary_field varchar(40),
                    raw_units jsonb NOT NULL DEFAULT '{}'::jsonb,
                    sentence_units jsonb NOT NULL DEFAULT '{}'::jsonb,
                    scene_assignments jsonb NOT NULL DEFAULT '[]'::jsonb,
                    unassigned_sentences jsonb NOT NULL DEFAULT '[]'::jsonb,
                    retry_inputs jsonb NOT NULL DEFAULT '[]'::jsonb,
                    retry_outputs jsonb NOT NULL DEFAULT '[]'::jsonb,
                    created_at timestamp(6) NOT NULL DEFAULT now(),
                    updated_at timestamp(6) NOT NULL DEFAULT now()
                )
                """);
        jdbcTemplate.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uk_benchmark_transcript_traces_analysis_id
                ON benchmark_transcript_unit_traces (benchmark_analysis_id)
                """);
        jdbcTemplate.execute("""
                CREATE INDEX IF NOT EXISTS idx_benchmark_transcript_traces_project_id
                ON benchmark_transcript_unit_traces (project_id)
                """);
        jdbcTemplate.execute("""
                CREATE INDEX IF NOT EXISTS idx_benchmark_transcript_traces_submission_id
                ON benchmark_transcript_unit_traces (benchmark_submission_id)
                """);
    }

    private void ensureGenerationRequestColumns() {
        jdbcTemplate.execute("ALTER TABLE generation_requests ADD COLUMN IF NOT EXISTS selected_creation_mode varchar(50)");
        jdbcTemplate.execute("ALTER TABLE generation_requests ADD COLUMN IF NOT EXISTS benchmark_analysis_id uuid");
        jdbcTemplate.execute("ALTER TABLE generation_requests ADD COLUMN IF NOT EXISTS reference_template_preparation_id uuid");
        jdbcTemplate.execute("ALTER TABLE generation_requests ADD COLUMN IF NOT EXISTS reference_template_payload jsonb");
    }

    private void refreshOutboxSignalTypeConstraint() {
        List<String> signalTypeConstraints = jdbcTemplate.queryForList("""
                SELECT conname
                FROM pg_constraint
                WHERE conrelid = to_regclass('project_workflow_outbox')
                  AND contype = 'c'
                  AND pg_get_constraintdef(oid) ILIKE '%signal_type%'
                """, String.class);

        for (String constraintName : signalTypeConstraints) {
            jdbcTemplate.execute("ALTER TABLE project_workflow_outbox DROP CONSTRAINT IF EXISTS " + quoteIdentifier(constraintName));
        }

        jdbcTemplate.execute("ALTER TABLE project_workflow_outbox DROP CONSTRAINT IF EXISTS " + OUTBOX_SIGNAL_CONSTRAINT);
        jdbcTemplate.execute("""
                ALTER TABLE project_workflow_outbox
                ADD CONSTRAINT chk_project_workflow_outbox_signal_type
                CHECK (signal_type IN (
                    'START_PROJECT',
                    'SUBMIT_BENCHMARK',
                    'SUBMIT_INTAKE',
                    'SUBMIT_PLANNING_MESSAGE',
                    'APPROVE_BRIEF',
                    'REQUEST_BRIEF_REVISION',
                    'REQUEST_REFERENCE_TEMPLATE_PREPARATION',
                    'REQUEST_GENERATION'
                ))
                """);
        log.info("Reference template schema compatibility check completed");
    }

    private String quoteIdentifier(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }
}
