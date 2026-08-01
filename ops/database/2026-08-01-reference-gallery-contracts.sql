-- P1 Slice A: combined history visibility, mutation idempotency, and
-- Reference private thumbnail identity. Forward-only; never execute from the
-- application and never run as part of this change.
BEGIN;

SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

-- P3 direct Reference guide generation operation. This is created first on a
-- fresh schema so every later ALTER/constraint lookup sees the final table.
CREATE TABLE public.reference_guide_generation_operations (
    reference_guide_generation_operation_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    reference_analysis_id uuid NOT NULL
        REFERENCES public.reference_analyses(reference_analysis_id) ON DELETE RESTRICT,
    idempotency_key varchar(128) NOT NULL,
    request_hash varchar(64) NOT NULL,
    output_profile varchar(80) NOT NULL,
    project_id uuid NOT NULL REFERENCES public.projects(project_id) ON DELETE RESTRICT,
    brief_version_id uuid NOT NULL REFERENCES public.brief_versions(brief_version_id) ON DELETE RESTRICT,
    start_project_outbox_id uuid NOT NULL
        REFERENCES public.project_workflow_outbox(outbox_id) ON DELETE RESTRICT,
    workflow_run_id varchar(200),
    workflow_started_at timestamp,
    generation_request_id uuid REFERENCES public.generation_requests(generation_request_id) ON DELETE RESTRICT,
    credit_event_id uuid REFERENCES public.credit_events(event_id) ON DELETE RESTRICT,
    request_generation_outbox_id uuid
        REFERENCES public.project_workflow_outbox(outbox_id) ON DELETE RESTRICT,
    status varchar(40) NOT NULL DEFAULT 'ADMISSION_PENDING',
    response_payload jsonb,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_reference_guide_generation_user_idempotency
        UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_reference_guide_generation_status CHECK (
        status IN ('ADMISSION_PENDING', 'WORKFLOW_STARTED', 'GENERATION_ENQUEUED',
                   'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED', 'START_RECOVERY_REQUIRED')
    ),
    CONSTRAINT ck_reference_guide_generation_workflow_pair CHECK (
        (workflow_run_id IS NULL) IS NOT DISTINCT FROM (workflow_started_at IS NULL)
    ),
    CONSTRAINT ck_reference_guide_generation_state CHECK (
        project_id IS NOT NULL
        AND brief_version_id IS NOT NULL
        AND start_project_outbox_id IS NOT NULL
        AND (
            (status = 'ADMISSION_PENDING'
             AND workflow_run_id IS NULL AND workflow_started_at IS NULL
             AND generation_request_id IS NULL AND credit_event_id IS NULL
             AND request_generation_outbox_id IS NULL)
            OR
            (status IN ('WORKFLOW_STARTED', 'START_RECOVERY_REQUIRED')
             AND workflow_run_id IS NOT NULL AND workflow_started_at IS NOT NULL
             AND generation_request_id IS NULL AND credit_event_id IS NULL
             AND request_generation_outbox_id IS NULL)
            OR
            (status IN ('GENERATION_ENQUEUED', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')
             AND workflow_run_id IS NOT NULL AND workflow_started_at IS NOT NULL
             AND generation_request_id IS NOT NULL AND credit_event_id IS NOT NULL
             AND request_generation_outbox_id IS NOT NULL)
        )
    )
);

DO $$
DECLARE
    missing_relations text;
BEGIN
    SELECT string_agg(required.relation_name, ', ' ORDER BY required.relation_name)
      INTO missing_relations
    FROM unnest(ARRAY[
        'users', 'projects', 'reference_analyses', 'common_reference_analyses'
    ]::text[]) AS required(relation_name)
    WHERE NOT EXISTS (
        SELECT 1
        FROM information_schema.tables table_info
        WHERE table_info.table_schema = 'public'
          AND table_info.table_name = required.relation_name
    );
    IF missing_relations IS NOT NULL THEN
        RAISE EXCEPTION 'required public relation(s) missing: %', missing_relations;
    END IF;
END $$;

ALTER TABLE public.projects
    ADD COLUMN IF NOT EXISTS history_visibility varchar(10) NOT NULL DEFAULT 'VISIBLE';
ALTER TABLE public.reference_analyses
    ADD COLUMN IF NOT EXISTS history_visibility varchar(10) NOT NULL DEFAULT 'VISIBLE';
ALTER TABLE public.reference_analyses
    ADD COLUMN IF NOT EXISTS thumbnail_storage_key text;
ALTER TABLE public.reference_analyses
    ADD COLUMN IF NOT EXISTS origin_type varchar(30) NOT NULL DEFAULT 'REFERENCE';
ALTER TABLE public.reference_analyses
    ADD COLUMN IF NOT EXISTS origin_project_id uuid;
ALTER TABLE public.reference_analyses
    ADD COLUMN IF NOT EXISTS origin_benchmark_analysis_id uuid;
ALTER TABLE public.common_reference_analyses
    ADD COLUMN IF NOT EXISTS history_visibility varchar(10) NOT NULL DEFAULT 'VISIBLE';

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_projects_history_visibility') THEN
        ALTER TABLE public.projects
            ADD CONSTRAINT ck_projects_history_visibility
            CHECK (history_visibility IN ('VISIBLE', 'HIDDEN'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_reference_analyses_history_visibility') THEN
        ALTER TABLE public.reference_analyses
            ADD CONSTRAINT ck_reference_analyses_history_visibility
            CHECK (history_visibility IN ('VISIBLE', 'HIDDEN'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_common_reference_analyses_history_visibility') THEN
        ALTER TABLE public.common_reference_analyses
            ADD CONSTRAINT ck_common_reference_analyses_history_visibility
            CHECK (history_visibility IN ('VISIBLE', 'HIDDEN'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_reference_analyses_thumbnail_storage_key') THEN
        ALTER TABLE public.reference_analyses
            ADD CONSTRAINT ck_reference_analyses_thumbnail_storage_key
            CHECK (thumbnail_storage_key IS NULL OR char_length(btrim(thumbnail_storage_key)) > 0);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_reference_analyses_origin_type') THEN
        ALTER TABLE public.reference_analyses
            ADD CONSTRAINT ck_reference_analyses_origin_type
            CHECK (origin_type IN ('REFERENCE', 'PROJECT_BENCHMARK'));
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.history_mutation_operations (
    history_mutation_operation_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    idempotency_key varchar(128) NOT NULL,
    operation_type varchar(30) NOT NULL,
    request_hash varchar(64) NOT NULL,
    request_payload jsonb NOT NULL,
    response_payload jsonb NOT NULL,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_history_mutation_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_history_mutation_operation_type
        CHECK (operation_type IN ('SINGLE_ITEM', 'BATCH'))
);

CREATE INDEX IF NOT EXISTS idx_projects_history_visibility
    ON public.projects (user_id, history_visibility, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_reference_analyses_history_visibility
    ON public.reference_analyses (user_id, history_visibility, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_common_reference_analyses_history_visibility
    ON public.common_reference_analyses (user_id, history_visibility, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_history_mutation_user_created
    ON public.history_mutation_operations (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.common_reference_analysis_lineage (
    common_analysis_id uuid NOT NULL
        REFERENCES public.common_reference_analyses(common_analysis_id) ON DELETE CASCADE,
    ordinal integer NOT NULL,
    leaf_source_id uuid NOT NULL REFERENCES public.reference_analyses(source_id) ON DELETE RESTRICT,
    selected_item_type varchar(20) NOT NULL,
    selected_item_id uuid NOT NULL,
    CONSTRAINT pk_common_reference_analysis_lineage PRIMARY KEY (common_analysis_id, ordinal),
    CONSTRAINT uk_common_reference_lineage_leaf UNIQUE (common_analysis_id, leaf_source_id),
    CONSTRAINT ck_common_reference_lineage_ordinal CHECK (ordinal >= 0),
    CONSTRAINT ck_common_reference_lineage_item_type CHECK (selected_item_type IN ('PROJECT', 'REFERENCE', 'COMMON'))
);

CREATE INDEX IF NOT EXISTS idx_common_reference_lineage_leaf
    ON public.common_reference_analysis_lineage (leaf_source_id);

CREATE TABLE IF NOT EXISTS public.common_reference_analysis_dispatches (
    common_reference_analysis_dispatch_id uuid PRIMARY KEY,
    common_analysis_id uuid NOT NULL
        REFERENCES public.common_reference_analyses(common_analysis_id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    idempotency_key varchar(128) NOT NULL,
    request_hash varchar(64) NOT NULL,
    workflow_id varchar(200) NOT NULL,
    workflow_input jsonb NOT NULL,
    status varchar(40) NOT NULL,
    attempt_count integer NOT NULL DEFAULT 0,
    next_attempt_at timestamp NOT NULL,
    lease_expires_at timestamp,
    last_run_id varchar(100),
    dispatched_at timestamp,
    last_error text,
    CONSTRAINT uk_common_reference_dispatch_analysis UNIQUE (common_analysis_id),
    CONSTRAINT uk_common_reference_dispatch_workflow UNIQUE (workflow_id),
    CONSTRAINT uk_common_reference_dispatch_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_common_reference_dispatch_status
        CHECK (status IN ('PENDING', 'DISPATCHING', 'DISPATCHED', 'FAILED', 'DEAD_LETTERED', 'EXPIRED')),
    CONSTRAINT ck_common_reference_dispatch_attempt CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_common_reference_dispatch_due
    ON public.common_reference_analysis_dispatches (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_common_reference_dispatch_lease
    ON public.common_reference_analysis_dispatches (status, lease_expires_at);

ALTER TABLE public.generation_requests
    ADD COLUMN IF NOT EXISTS reference_analysis_id uuid;

CREATE INDEX IF NOT EXISTS idx_reference_guide_generation_reference_analysis
    ON public.reference_guide_generation_operations (user_id, reference_analysis_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reference_guide_generation_request
    ON public.reference_guide_generation_operations (generation_request_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_reference_guide_generation_workflow_run
    ON public.reference_guide_generation_operations (workflow_run_id)
    WHERE workflow_run_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_reference_guide_generation_project
    ON public.reference_guide_generation_operations (project_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_reference_guide_generation_brief_version
    ON public.reference_guide_generation_operations (brief_version_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_reference_guide_generation_request
    ON public.reference_guide_generation_operations (generation_request_id)
    WHERE generation_request_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_reference_guide_generation_credit_event
    ON public.reference_guide_generation_operations (credit_event_id)
    WHERE credit_event_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_reference_guide_generation_request_outbox
    ON public.reference_guide_generation_operations (request_generation_outbox_id)
    WHERE request_generation_outbox_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_reference_guide_generation_recovery
    ON public.reference_guide_generation_operations (workflow_started_at ASC, reference_guide_generation_operation_id ASC)
    WHERE status = 'WORKFLOW_STARTED'
      AND workflow_run_id IS NOT NULL
      AND workflow_started_at IS NOT NULL
      AND generation_request_id IS NULL
      AND credit_event_id IS NULL
      AND request_generation_outbox_id IS NULL;

COMMIT;

SELECT table_name, column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'public'
  AND ((table_name = 'projects' AND column_name = 'history_visibility')
    OR (table_name = 'reference_analyses' AND column_name IN ('history_visibility', 'thumbnail_storage_key', 'origin_type', 'origin_project_id', 'origin_benchmark_analysis_id'))
    OR (table_name = 'common_reference_analyses' AND column_name = 'history_visibility'))
ORDER BY table_name, column_name;

SELECT COUNT(*) AS invalid_visibility_rows
FROM (
    SELECT history_visibility FROM public.projects
    UNION ALL SELECT history_visibility FROM public.reference_analyses
    UNION ALL SELECT history_visibility FROM public.common_reference_analyses
) visibility_rows
WHERE history_visibility NOT IN ('VISIBLE', 'HIDDEN');

SELECT COUNT(*) AS invalid_thumbnail_rows
FROM public.reference_analyses
WHERE thumbnail_storage_key IS NOT NULL
  AND char_length(btrim(thumbnail_storage_key)) = 0;

SELECT COUNT(*) AS invalid_origin_rows
FROM public.reference_analyses
WHERE origin_type NOT IN ('REFERENCE', 'PROJECT_BENCHMARK');

SELECT COUNT(*) AS invalid_common_lineage_rows
FROM public.common_reference_analysis_lineage lineage
WHERE lineage.ordinal < 0
   OR NOT EXISTS (
       SELECT 1 FROM public.common_reference_analyses common
       WHERE common.common_analysis_id = lineage.common_analysis_id
   )
   OR NOT EXISTS (
       SELECT 1 FROM public.reference_analyses reference
       WHERE reference.source_id = lineage.leaf_source_id
   );

SELECT COUNT(*) AS invalid_reference_guide_operation_state_rows
FROM public.reference_guide_generation_operations
WHERE project_id IS NULL
   OR brief_version_id IS NULL
   OR start_project_outbox_id IS NULL
   OR ((workflow_run_id IS NULL) IS DISTINCT FROM (workflow_started_at IS NULL))
   OR (status = 'ADMISSION_PENDING'
       AND (workflow_run_id IS NOT NULL OR workflow_started_at IS NOT NULL
            OR generation_request_id IS NOT NULL OR credit_event_id IS NOT NULL
            OR request_generation_outbox_id IS NOT NULL))
   OR (status IN ('WORKFLOW_STARTED', 'START_RECOVERY_REQUIRED')
       AND (workflow_run_id IS NULL OR workflow_started_at IS NULL
            OR generation_request_id IS NOT NULL OR credit_event_id IS NOT NULL
            OR request_generation_outbox_id IS NOT NULL))
   OR (status IN ('GENERATION_ENQUEUED', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')
       AND (workflow_run_id IS NULL OR workflow_started_at IS NULL
            OR generation_request_id IS NULL OR credit_event_id IS NULL
            OR request_generation_outbox_id IS NULL));

SELECT reference_guide_generation_operation_id, workflow_started_at
FROM public.reference_guide_generation_operations
WHERE status = 'WORKFLOW_STARTED'
  AND workflow_run_id IS NOT NULL
  AND workflow_started_at IS NOT NULL
  AND generation_request_id IS NULL
  AND credit_event_id IS NULL
  AND request_generation_outbox_id IS NULL
ORDER BY workflow_started_at ASC, reference_guide_generation_operation_id ASC
LIMIT 100;
