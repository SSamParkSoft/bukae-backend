-- Additive display snapshot columns for exact retention generation benchmark display.
-- Apply after the v2 retention schema. This file never infers from title, URL, or latest data.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.projects
    ADD COLUMN IF NOT EXISTS retention_display_main_text text,
    ADD COLUMN IF NOT EXISTS retention_display_thumbnail_storage_key text;

ALTER TABLE public.projects
    DROP CONSTRAINT IF EXISTS ck_projects_retention_display_scope_v1,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_display_redacted_v1;

ALTER TABLE public.projects
    ADD CONSTRAINT ck_projects_retention_display_scope_v1 CHECK (
        retention_display_thumbnail_storage_key IS NULL
        OR retention_display_thumbnail_storage_key LIKE
            'users/' || user_id::text || '/projects/' || project_id::text || '/%'
    ),
    ADD CONSTRAINT ck_projects_retention_display_redacted_v1 CHECK (
        retention_status IS NULL
        OR retention_status NOT IN ('LEGACY_EXEMPT', 'PURGED')
        OR (
            retention_display_main_text IS NULL
            AND retention_display_thumbnail_storage_key IS NULL
        )
    );

COMMIT;
