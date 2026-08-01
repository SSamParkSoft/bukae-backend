-- P1 Slice A: combined history visibility, mutation idempotency, and
-- Reference private thumbnail identity. Forward-only; never execute from the
-- application and never run as part of this change.
BEGIN;

SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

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
