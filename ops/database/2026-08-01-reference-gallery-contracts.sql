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

COMMIT;

SELECT table_name, column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'public'
  AND ((table_name = 'projects' AND column_name = 'history_visibility')
    OR (table_name = 'reference_analyses' AND column_name IN ('history_visibility', 'thumbnail_storage_key'))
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
