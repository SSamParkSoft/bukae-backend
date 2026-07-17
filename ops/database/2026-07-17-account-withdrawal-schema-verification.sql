-- Read-only account withdrawal schema verification.
-- The first result is the canonical 43-row scope matrix: 9 FK, 34 NO_FK.

WITH scoped_columns AS (
    SELECT table_name, column_name, data_type, is_nullable
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND column_name IN ('user_id', 'project_id', 'generation_request_id')
      AND table_name IN (
        'ai_observability_events', 'audit_events', 'benchmark_analyses',
        'benchmark_analysis_views', 'benchmark_submissions',
        'benchmark_transcript_unit_traces', 'brief_versions', 'brief_views',
        'credit_allocations', 'credit_buckets', 'credit_events', 'credit_history',
        'generated_artifacts', 'generation_requests', 'generation_views',
        'intake_submissions', 'payment_transactions', 'planning_messages',
        'planning_sessions', 'planning_views', 'product_events',
        'product_fact_sheets', 'project_command_reservations', 'project_events',
        'project_runtime_callback_receipts', 'project_views',
        'project_workflow_outbox', 'projects', 'reference_template_preparations',
        'refresh_tokens', 'subscription_periods', 'subscriptions',
        'top_up_purchases', 'user_credits', 'user_roles'
      )
), foreign_keys AS (
    SELECT tc.table_name,
           kcu.column_name,
           tc.constraint_name,
           ccu.table_name AS referenced_table,
           ccu.column_name AS referenced_column,
           rc.delete_rule,
           pg_get_constraintdef(pc.oid) AS definition
    FROM information_schema.table_constraints tc
    JOIN information_schema.key_column_usage kcu
      ON kcu.constraint_schema = tc.constraint_schema
     AND kcu.constraint_name = tc.constraint_name
     AND kcu.table_name = tc.table_name
    JOIN information_schema.constraint_column_usage ccu
      ON ccu.constraint_schema = tc.constraint_schema
     AND ccu.constraint_name = tc.constraint_name
    JOIN information_schema.referential_constraints rc
      ON rc.constraint_schema = tc.constraint_schema
     AND rc.constraint_name = tc.constraint_name
    JOIN pg_constraint pc
      ON pc.conname = tc.constraint_name
     AND pc.conrelid = format('%I.%I', tc.table_schema, tc.table_name)::regclass
    WHERE tc.table_schema = 'public' AND tc.constraint_type = 'FOREIGN KEY'
)
SELECT 'FK_COVERAGE' AS section,
       scoped.table_name,
       scoped.column_name AS scope_key,
       CASE WHEN fk.constraint_name IS NULL THEN 'NO_FK' ELSE 'FK' END AS coverage,
       jsonb_build_object(
           'data_type', scoped.data_type,
           'is_nullable', scoped.is_nullable,
           'constraint', fk.constraint_name,
           'definition', fk.definition,
           'delete_rule', fk.delete_rule,
           'referenced_table', fk.referenced_table,
           'referenced_column', fk.referenced_column
       ) AS detail
FROM scoped_columns scoped
LEFT JOIN foreign_keys fk
  ON fk.table_name = scoped.table_name
 AND fk.column_name = scoped.column_name
ORDER BY scoped.table_name, scoped.column_name;

WITH expected AS (
    SELECT * FROM (VALUES
        ('users', 'withdrawn_at'),
        ('users', 'anonymized_at'),
        ('users', 'access_revoked_at'),
        ('users', 'beta_initial_grant_eligible'),
        ('account_identity_tombstones', 'tombstone_id'),
        ('account_identity_tombstones', 'provider'),
        ('account_identity_tombstones', 'provider_subject_hash'),
        ('account_identity_tombstones', 'withdrawn_user_id'),
        ('account_identity_tombstones', 'beta_granted'),
        ('account_identity_tombstones', 'retention_until'),
        ('account_identity_tombstones', 'created_at'),
        ('account_identity_tombstones', 'updated_at'),
        ('account_withdrawal_cleanups', 'cleanup_id'),
        ('account_withdrawal_cleanups', 'user_id'),
        ('account_withdrawal_cleanups', 'status'),
        ('account_withdrawal_cleanups', 'attempts'),
        ('account_withdrawal_cleanups', 'next_attempt_at'),
        ('account_withdrawal_cleanups', 'processing_started_at'),
        ('account_withdrawal_cleanups', 'claim_token'),
        ('account_withdrawal_cleanups', 'last_error'),
        ('account_withdrawal_cleanups', 'completed_at'),
        ('account_withdrawal_cleanups', 'created_at'),
        ('account_withdrawal_cleanups', 'updated_at')
    ) AS columns(table_name, column_name)
)
SELECT 'LIFECYCLE_COLUMNS' AS section,
       expected.table_name,
       expected.column_name,
       columns.data_type,
       columns.is_nullable,
       columns.column_default
FROM expected
LEFT JOIN information_schema.columns columns
  ON columns.table_schema = 'public'
 AND columns.table_name = expected.table_name
 AND columns.column_name = expected.column_name
ORDER BY expected.table_name, expected.column_name;

SELECT 'TELEMETRY_COLUMNS' AS section,
       table_name,
       column_name,
       data_type,
       is_nullable
FROM information_schema.columns
WHERE table_schema = 'public'
  AND (table_name, column_name) IN (
      ('ai_observability_events', 'user_id'),
      ('ai_observability_events', 'project_id'),
      ('ai_observability_events', 'idempotency_key'),
      ('ai_observability_events', 'workflow_id'),
      ('ai_observability_events', 'workflow_run_id'),
      ('ai_observability_events', 'artifact_storage_key'),
      ('ai_observability_events', 'artifact_checksum'),
      ('ai_observability_events', 'failure_reason'),
      ('ai_observability_events', 'payload_summary'),
      ('ai_observability_events', 'privacy_classification'),
      ('ai_observability_events', 'redaction_status'),
      ('audit_events', 'actor_user_id'),
      ('audit_events', 'target_user_id'),
      ('audit_events', 'project_id'),
      ('audit_events', 'trace_id'),
      ('audit_events', 'ip_hash'),
      ('audit_events', 'user_agent_hash'),
      ('audit_events', 'properties'),
      ('product_events', 'user_id'),
      ('product_events', 'project_id'),
      ('product_events', 'session_id'),
      ('product_events', 'trace_id'),
      ('product_events', 'page_path'),
      ('product_events', 'properties'),
      ('product_events', 'privacy_classification'),
      ('product_events', 'redaction_status')
  )
ORDER BY table_name, column_name;

SELECT 'TELEMETRY_JSON_CONSTRAINTS' AS section,
       table_name,
       column_name,
       data_type,
       is_nullable
FROM information_schema.columns
WHERE table_schema = 'public'
  AND ((table_name = 'ai_observability_events' AND column_name = 'payload_summary')
    OR (table_name IN ('audit_events', 'product_events') AND column_name = 'properties'))
ORDER BY table_name, column_name;

SELECT 'TELEMETRY_IDEMPOTENCY_INDEX' AS section,
       indexname,
       indexdef
FROM pg_indexes
WHERE schemaname = 'public'
  AND tablename = 'ai_observability_events'
  AND indexdef ILIKE '%UNIQUE%idempotency_key%';

SELECT 'LIFECYCLE_CONSTRAINTS' AS section,
       relation.relname AS table_name,
       conname,
       contype,
       pg_get_constraintdef(pc.oid) AS definition
FROM pg_constraint pc
JOIN pg_class relation ON relation.oid = pc.conrelid
JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
WHERE namespace.nspname = 'public'
  AND pc.conrelid IN (
      'public.account_identity_tombstones'::regclass,
      'public.account_withdrawal_cleanups'::regclass,
      'public.credit_events'::regclass
  )
  AND pc.conname IN (
      'uk_account_identity_tombstones_identity',
      'uk_account_withdrawal_cleanups_user',
      'ck_account_withdrawal_cleanups_status',
      'ck_account_withdrawal_cleanups_claim',
      'ck_credit_events_type_v2'
  )
ORDER BY table_name, conname;

SELECT 'LIFECYCLE_FK_DELETE_RULES' AS section,
       relation.relname AS table_name,
       conname,
       pg_get_constraintdef(pc.oid) AS definition
FROM pg_constraint pc
JOIN pg_class relation ON relation.oid = pc.conrelid
JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
WHERE namespace.nspname = 'public'
  AND pc.contype = 'f'
  AND pc.conrelid IN (
      'public.account_identity_tombstones'::regclass,
      'public.account_withdrawal_cleanups'::regclass
  )
ORDER BY table_name, conname;
