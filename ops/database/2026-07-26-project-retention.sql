-- Additive project retention snapshot and purge lease schema.
-- Apply only after the read-only schema gate; no project data is changed here.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.projects
    ADD COLUMN IF NOT EXISTS retention_analysis_id uuid,
    ADD COLUMN IF NOT EXISTS retention_plan varchar(20),
    ADD COLUMN IF NOT EXISTS retention_started_at timestamp without time zone,
    ADD COLUMN IF NOT EXISTS retention_expires_at timestamp without time zone,
    ADD COLUMN IF NOT EXISTS retention_status varchar(30),
    ADD COLUMN IF NOT EXISTS purged_at timestamp without time zone,
    ADD COLUMN IF NOT EXISTS retention_purge_claim_token uuid,
    ADD COLUMN IF NOT EXISTS retention_purge_claimed_at timestamp without time zone,
    ADD COLUMN IF NOT EXISTS retention_purge_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS retention_purge_next_attempt_at timestamp without time zone,
    ADD COLUMN IF NOT EXISTS retention_purge_last_error varchar(120);

UPDATE public.projects
SET retention_purge_attempts = 0
WHERE retention_purge_attempts IS NULL;

ALTER TABLE public.projects
    ALTER COLUMN retention_purge_attempts SET DEFAULT 0,
    ALTER COLUMN retention_purge_attempts SET NOT NULL;

ALTER TABLE public.projects
    DROP CONSTRAINT IF EXISTS ck_projects_retention_plan,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_status,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_snapshot,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_purge_claim,
    DROP CONSTRAINT IF EXISTS ck_projects_retention_purge_attempts;

ALTER TABLE public.projects
    ADD CONSTRAINT ck_projects_retention_plan CHECK (
        retention_plan IS NULL OR retention_plan IN ('BETA', 'PRO')
    ),
    ADD CONSTRAINT ck_projects_retention_status CHECK (
        retention_status IS NULL OR retention_status IN ('ACTIVE', 'PURGING', 'PURGED', 'PURGE_FAILED')
    ),
    ADD CONSTRAINT ck_projects_retention_snapshot CHECK (
        (retention_analysis_id IS NULL AND retention_plan IS NULL
            AND retention_started_at IS NULL AND retention_expires_at IS NULL)
        OR
        (retention_status = 'PURGED' AND retention_analysis_id IS NULL
            AND retention_plan IS NOT NULL AND retention_started_at IS NOT NULL
            AND retention_expires_at IS NOT NULL AND retention_expires_at > retention_started_at)
        OR
        (retention_analysis_id IS NOT NULL AND retention_plan IS NOT NULL
            AND retention_started_at IS NOT NULL AND retention_expires_at IS NOT NULL
            AND retention_expires_at > retention_started_at)
    ),
    ADD CONSTRAINT ck_projects_retention_purge_claim CHECK (
        (retention_purge_claim_token IS NULL AND retention_purge_claimed_at IS NULL)
        OR
        (retention_purge_claim_token IS NOT NULL AND retention_purge_claimed_at IS NOT NULL)
    ),
    ADD CONSTRAINT ck_projects_retention_purge_attempts CHECK (
        retention_purge_attempts >= 0
    );

CREATE INDEX IF NOT EXISTS idx_projects_retention_expiry
    ON public.projects (retention_status, retention_expires_at);

COMMIT;
