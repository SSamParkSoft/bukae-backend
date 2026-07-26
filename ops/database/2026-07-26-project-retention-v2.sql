-- Revised project retention snapshot contract.
-- This is additive over 2026-07-26-project-retention.sql.
-- It is intentionally not auto-applied by the application.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.generation_requests
    ADD COLUMN IF NOT EXISTS platform_type varchar(20);

ALTER TABLE public.projects
    ADD COLUMN IF NOT EXISTS retention_source_generation_request_id uuid,
    ADD COLUMN IF NOT EXISTS retention_platform_type varchar(20),
    ADD COLUMN IF NOT EXISTS platform_type varchar(20);

ALTER TABLE public.generation_requests
    DROP CONSTRAINT IF EXISTS ck_generation_requests_platform_type;

ALTER TABLE public.generation_requests
    ADD CONSTRAINT ck_generation_requests_platform_type CHECK (
        platform_type IS NULL OR platform_type IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
    );

ALTER TABLE public.projects
    DROP CONSTRAINT IF EXISTS ck_projects_retention_status,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_snapshot,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_snapshot_v2,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_platform_type,
    DROP CONSTRAINT IF EXISTS ck_projects_platform_type;

ALTER TABLE public.projects
    ADD CONSTRAINT ck_projects_retention_status CHECK (
        retention_status IS NULL OR retention_status IN (
            'ACTIVE', 'LEGACY_EXEMPT', 'PURGING', 'PURGED', 'PURGE_FAILED'
        )
    ),
    ADD CONSTRAINT ck_projects_retention_platform_type CHECK (
        retention_platform_type IS NULL
        OR retention_platform_type IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
    ),
    ADD CONSTRAINT ck_projects_platform_type CHECK (
        platform_type IS NULL OR platform_type IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
    ),
    ADD CONSTRAINT ck_projects_retention_snapshot_v2 CHECK (
        (
            retention_status IS NULL
            AND retention_source_generation_request_id IS NULL
            AND retention_platform_type IS NULL
            AND retention_analysis_id IS NULL
            AND retention_plan IS NULL
            AND retention_started_at IS NULL
            AND retention_expires_at IS NULL
        )
        OR (
            retention_status = 'LEGACY_EXEMPT'
            AND retention_source_generation_request_id IS NOT NULL
            AND retention_platform_type IS NULL
            AND retention_analysis_id IS NULL
            AND retention_plan IS NULL
            AND retention_started_at IS NOT NULL
            AND retention_expires_at IS NULL
        )
        OR (
            retention_status IN ('ACTIVE', 'PURGING', 'PURGE_FAILED')
            AND retention_source_generation_request_id IS NOT NULL
            AND retention_platform_type IS NOT NULL
            AND platform_type = retention_platform_type
            AND retention_plan IS NOT NULL
            AND retention_started_at IS NOT NULL
            AND retention_expires_at IS NOT NULL
            AND retention_expires_at > retention_started_at
        )
        OR (
            retention_status = 'PURGED'
            AND retention_analysis_id IS NULL
            AND retention_plan IS NOT NULL
            AND retention_started_at IS NOT NULL
            AND retention_expires_at IS NOT NULL
            AND retention_expires_at > retention_started_at
        )
    );

CREATE INDEX IF NOT EXISTS idx_projects_retention_source_generation
    ON public.projects (retention_source_generation_request_id);

COMMIT;
