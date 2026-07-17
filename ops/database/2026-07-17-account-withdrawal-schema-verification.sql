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
    SELECT child.relname AS table_name,
           child_column.attname AS column_name,
           pc.conname AS constraint_name,
           parent.relname AS referenced_table,
           parent_column.attname AS referenced_column,
           CASE pc.confdeltype
               WHEN 'c' THEN 'CASCADE'
               WHEN 'r' THEN 'RESTRICT'
               WHEN 'a' THEN 'NO ACTION'
               WHEN 'n' THEN 'SET NULL'
               WHEN 'd' THEN 'SET DEFAULT'
           END AS delete_rule,
           pg_get_constraintdef(pc.oid) AS definition
    FROM pg_constraint pc
    JOIN pg_class child ON child.oid = pc.conrelid
    JOIN pg_namespace child_schema ON child_schema.oid = child.relnamespace
    JOIN pg_class parent ON parent.oid = pc.confrelid
    JOIN pg_attribute child_column
      ON child_column.attrelid = pc.conrelid
     AND child_column.attnum = pc.conkey[1]
    JOIN pg_attribute parent_column
      ON parent_column.attrelid = pc.confrelid
     AND parent_column.attnum = pc.confkey[1]
    WHERE child_schema.nspname = 'public'
      AND pc.contype = 'f'
      AND array_length(pc.conkey, 1) = 1
      AND pc.conrelid = format('%I.%I', child_schema.nspname, child.relname)::regclass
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

DO $$
DECLARE
    scope_total integer;
    scope_fk integer;
    scope_no_fk integer;
BEGIN
    WITH scoped_columns AS (
        SELECT table_name, column_name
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
        SELECT child.relname AS table_name,
               child_column.attname AS column_name
        FROM pg_constraint pc
        JOIN pg_class child ON child.oid = pc.conrelid
        JOIN pg_namespace child_schema ON child_schema.oid = child.relnamespace
        JOIN pg_attribute child_column
          ON child_column.attrelid = pc.conrelid
         AND child_column.attnum = pc.conkey[1]
        WHERE child_schema.nspname = 'public'
          AND pc.contype = 'f'
          AND array_length(pc.conkey, 1) = 1
          AND pc.conrelid = format('%I.%I', child_schema.nspname, child.relname)::regclass
    ), coverage AS (
        SELECT scoped.table_name,
               scoped.column_name,
               CASE WHEN fk.table_name IS NULL THEN 'NO_FK' ELSE 'FK' END AS coverage
        FROM scoped_columns scoped
        LEFT JOIN foreign_keys fk
          ON fk.table_name = scoped.table_name
         AND fk.column_name = scoped.column_name
    )
    SELECT count(*),
           count(*) FILTER (WHERE coverage = 'FK'),
           count(*) FILTER (WHERE coverage = 'NO_FK')
      INTO scope_total, scope_fk, scope_no_fk
    FROM coverage;

    IF scope_total <> 43 OR scope_fk <> 9 OR scope_no_fk <> 34 THEN
        RAISE EXCEPTION 'canonical FK scope mismatch: total=%, fk=%, no_fk=%; expected 43/9/34',
            scope_total, scope_fk, scope_no_fk;
    END IF;
END
$$;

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

DO $$
DECLARE
    lifecycle_missing integer;
    lifecycle_mismatch integer;
    telemetry_missing integer;
    telemetry_mismatch integer;
    jsonb_shape integer;
BEGIN
    WITH expected(table_name, column_name, data_type, is_nullable, max_length) AS (
        VALUES
            ('users', 'withdrawn_at', 'timestamp with time zone', 'YES', NULL::integer),
            ('users', 'anonymized_at', 'timestamp with time zone', 'YES', NULL::integer),
            ('users', 'access_revoked_at', 'timestamp with time zone', 'YES', NULL::integer),
            ('users', 'beta_initial_grant_eligible', 'boolean', 'NO', NULL::integer),
            ('account_identity_tombstones', 'tombstone_id', 'uuid', 'NO', NULL::integer),
            ('account_identity_tombstones', 'provider', 'character varying', 'NO', 20),
            ('account_identity_tombstones', 'provider_subject_hash', 'character varying', 'NO', 64),
            ('account_identity_tombstones', 'withdrawn_user_id', 'uuid', 'NO', NULL::integer),
            ('account_identity_tombstones', 'beta_granted', 'boolean', 'NO', NULL::integer),
            ('account_identity_tombstones', 'retention_until', 'timestamp with time zone', 'YES', NULL::integer),
            ('account_identity_tombstones', 'created_at', 'timestamp with time zone', 'NO', NULL::integer),
            ('account_identity_tombstones', 'updated_at', 'timestamp with time zone', 'NO', NULL::integer),
            ('account_withdrawal_cleanups', 'cleanup_id', 'uuid', 'NO', NULL::integer),
            ('account_withdrawal_cleanups', 'user_id', 'uuid', 'NO', NULL::integer),
            ('account_withdrawal_cleanups', 'status', 'character varying', 'NO', 30),
            ('account_withdrawal_cleanups', 'attempts', 'integer', 'NO', NULL::integer),
            ('account_withdrawal_cleanups', 'next_attempt_at', 'timestamp with time zone', 'NO', NULL::integer),
            ('account_withdrawal_cleanups', 'processing_started_at', 'timestamp with time zone', 'YES', NULL::integer),
            ('account_withdrawal_cleanups', 'claim_token', 'uuid', 'YES', NULL::integer),
            ('account_withdrawal_cleanups', 'last_error', 'text', 'YES', NULL::integer),
            ('account_withdrawal_cleanups', 'completed_at', 'timestamp with time zone', 'YES', NULL::integer),
            ('account_withdrawal_cleanups', 'created_at', 'timestamp with time zone', 'NO', NULL::integer),
            ('account_withdrawal_cleanups', 'updated_at', 'timestamp with time zone', 'NO', NULL::integer)
    ), actual AS (
        SELECT expected.*,
               columns.column_name AS actual_column,
               columns.data_type AS actual_type,
               columns.is_nullable AS actual_nullable,
               columns.character_maximum_length AS actual_length
        FROM expected
        LEFT JOIN information_schema.columns columns
          ON columns.table_schema = 'public'
         AND columns.table_name = expected.table_name
         AND columns.column_name = expected.column_name
    )
    SELECT count(*) FILTER (WHERE actual_column IS NULL),
           count(*) FILTER (
               WHERE actual_column IS NOT NULL
                 AND (actual_type, actual_nullable, actual_length)
                     IS DISTINCT FROM (data_type, is_nullable, max_length)
           )
      INTO lifecycle_missing, lifecycle_mismatch
    FROM actual;

    IF lifecycle_missing <> 0 OR lifecycle_mismatch <> 0 THEN
        RAISE EXCEPTION 'lifecycle column shape mismatch: missing=%, mismatched=%',
            lifecycle_missing, lifecycle_mismatch;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'users'
          AND column_name = 'beta_initial_grant_eligible'
          AND column_default ILIKE '%true%'
    ) THEN
        RAISE EXCEPTION 'users.beta_initial_grant_eligible true default is missing';
    END IF;

    WITH expected(table_name, column_name, data_type, is_nullable) AS (
        VALUES
            ('ai_observability_events', 'user_id', 'uuid', 'YES'),
            ('ai_observability_events', 'project_id', 'uuid', 'YES'),
            ('ai_observability_events', 'idempotency_key', 'character varying', 'NO'),
            ('ai_observability_events', 'workflow_id', 'character varying', 'YES'),
            ('ai_observability_events', 'workflow_run_id', 'character varying', 'YES'),
            ('ai_observability_events', 'artifact_storage_key', 'text', 'YES'),
            ('ai_observability_events', 'artifact_checksum', 'character varying', 'YES'),
            ('ai_observability_events', 'failure_reason', 'text', 'YES'),
            ('ai_observability_events', 'payload_summary', 'jsonb', 'NO'),
            ('ai_observability_events', 'privacy_classification', 'character varying', 'NO'),
            ('ai_observability_events', 'redaction_status', 'character varying', 'NO'),
            ('audit_events', 'actor_user_id', 'uuid', 'YES'),
            ('audit_events', 'target_user_id', 'uuid', 'YES'),
            ('audit_events', 'project_id', 'uuid', 'YES'),
            ('audit_events', 'trace_id', 'character varying', 'YES'),
            ('audit_events', 'ip_hash', 'character varying', 'YES'),
            ('audit_events', 'user_agent_hash', 'character varying', 'YES'),
            ('audit_events', 'properties', 'jsonb', 'NO'),
            ('product_events', 'user_id', 'uuid', 'YES'),
            ('product_events', 'project_id', 'uuid', 'YES'),
            ('product_events', 'session_id', 'character varying', 'YES'),
            ('product_events', 'trace_id', 'character varying', 'YES'),
            ('product_events', 'page_path', 'character varying', 'YES'),
            ('product_events', 'properties', 'jsonb', 'NO'),
            ('product_events', 'privacy_classification', 'character varying', 'NO'),
            ('product_events', 'redaction_status', 'character varying', 'NO')
    ), actual AS (
        SELECT expected.*,
               columns.column_name AS actual_column,
               columns.data_type AS actual_type,
               columns.is_nullable AS actual_nullable
        FROM expected
        LEFT JOIN information_schema.columns columns
          ON columns.table_schema = 'public'
         AND columns.table_name = expected.table_name
         AND columns.column_name = expected.column_name
    )
    SELECT count(*) FILTER (WHERE actual_column IS NULL),
           count(*) FILTER (
               WHERE actual_column IS NOT NULL
                 AND (actual_type, actual_nullable) IS DISTINCT FROM (data_type, is_nullable)
           )
      INTO telemetry_missing, telemetry_mismatch
    FROM actual;

    IF telemetry_missing <> 0 OR telemetry_mismatch <> 0 THEN
        RAISE EXCEPTION 'telemetry required shape mismatch: missing=%, mismatched=%',
            telemetry_missing, telemetry_mismatch;
    END IF;

    SELECT count(*) INTO jsonb_shape
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND ((table_name = 'ai_observability_events' AND column_name = 'payload_summary')
        OR (table_name IN ('audit_events', 'product_events') AND column_name = 'properties'))
      AND data_type = 'jsonb'
      AND is_nullable = 'NO';
    IF jsonb_shape <> 3 THEN
        RAISE EXCEPTION 'telemetry JSONB shape mismatch: expected 3 non-null jsonb columns, found %', jsonb_shape;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_index index_info
        WHERE index_info.indrelid = 'public.ai_observability_events'::regclass
          AND index_info.indisunique
          AND index_info.indnkeyatts = 1
          AND EXISTS (
              SELECT 1
              FROM pg_attribute index_column
              WHERE index_column.attrelid = index_info.indexrelid
                AND index_column.attnum = 1
                AND index_column.attname = 'idempotency_key'
          )
    ) THEN
        RAISE EXCEPTION 'ai_observability_events unique idempotency_key index is missing';
    END IF;
END
$$;

DO $$
DECLARE
    lifecycle_constraint_missing integer;
BEGIN
    WITH expected(table_name, constraint_name, constraint_type) AS (
        VALUES
            ('account_identity_tombstones', 'uk_account_identity_tombstones_identity', 'u'),
            ('account_withdrawal_cleanups', 'uk_account_withdrawal_cleanups_user', 'u'),
            ('account_withdrawal_cleanups', 'ck_account_withdrawal_cleanups_status', 'c'),
            ('account_withdrawal_cleanups', 'ck_account_withdrawal_cleanups_claim', 'c'),
            ('credit_events', 'ck_credit_events_type_v2', 'c'),
            ('credit_history', 'ck_credit_history_type', 'c')
    )
    SELECT count(*) FILTER (WHERE constraints.oid IS NULL)
      INTO lifecycle_constraint_missing
    FROM expected
    LEFT JOIN pg_constraint constraints
      ON constraints.conrelid = format('public.%I', expected.table_name)::regclass
     AND constraints.conname = expected.constraint_name
     AND constraints.contype = expected.constraint_type;

    IF lifecycle_constraint_missing <> 0 THEN
        RAISE EXCEPTION 'lifecycle constraints missing or attached to wrong table: %', lifecycle_constraint_missing;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.credit_events'::regclass
          AND conname = 'ck_credit_events_type_v2'
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%ACCOUNT_WITHDRAWAL%'
          AND pg_get_constraintdef(oid) NOT ILIKE '%UNKNOWN%'
    ) THEN
        RAISE EXCEPTION 'credit_events type constraint must allow ACCOUNT_WITHDRAWAL and reject UNKNOWN';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.credit_history'::regclass
          AND conname = 'ck_credit_history_type'
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%ACCOUNT_WITHDRAWAL%'
          AND pg_get_constraintdef(oid) NOT ILIKE '%UNKNOWN%'
    ) THEN
        RAISE EXCEPTION 'credit_history type constraint must allow ACCOUNT_WITHDRAWAL and reject UNKNOWN';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.account_withdrawal_cleanups'::regclass
          AND conname = 'ck_account_withdrawal_cleanups_claim'
          AND pg_get_constraintdef(oid) ILIKE '%claim_token IS NOT NULL%'
          AND pg_get_constraintdef(oid) ILIKE '%processing_started_at IS NOT NULL%'
    ) THEN
        RAISE EXCEPTION 'cleanup claim ownership constraint is incomplete';
    END IF;

    IF (SELECT count(*) FROM pg_constraint
        WHERE conrelid IN ('public.account_identity_tombstones'::regclass,
                           'public.account_withdrawal_cleanups'::regclass)
          AND contype = 'f'
          AND pg_get_constraintdef(oid) ILIKE '%ON DELETE RESTRICT%') <> 2 THEN
        RAISE EXCEPTION 'lifecycle user foreign keys must both be ON DELETE RESTRICT';
    END IF;
END
$$;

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
      'ck_credit_events_type_v2',
      'ck_credit_history_type'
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
