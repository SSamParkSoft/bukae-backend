-- Fail-closed backfill for completed project retention snapshots.
-- The selected analysis is the one used by the final completed generation view,
-- not the newest analysis belonging to the project.
BEGIN;

SET LOCAL lock_timeout = '5s';

CREATE TEMP TABLE project_retention_backfill_candidates ON COMMIT DROP AS
WITH final_completed_generation AS (
    SELECT
        p.project_id,
        p.user_id,
        gr.generation_request_id,
        gr.benchmark_analysis_id,
        gr.completed_at,
        ROW_NUMBER() OVER (
            PARTITION BY p.project_id
            ORDER BY gr.completed_at DESC NULLS FIRST, gr.generation_request_id DESC
        ) AS candidate_rank
    FROM public.projects p
    LEFT JOIN public.generation_views gv
        ON gv.project_id = p.project_id
       AND gv.generation_status = 'COMPLETED'
    LEFT JOIN public.generation_requests gr
        ON gr.generation_request_id = gv.generation_request_id
       AND gr.project_id = p.project_id
       AND gr.status = 'COMPLETED'
    WHERE p.status = 'COMPLETED'
      AND p.retention_status IS DISTINCT FROM 'PURGED'
)
SELECT
    c.project_id,
    c.user_id,
    c.generation_request_id,
    c.benchmark_analysis_id,
    ba.completed_at,
    bs.platform_type
FROM final_completed_generation c
LEFT JOIN public.benchmark_analyses ba
    ON ba.benchmark_analysis_id = c.benchmark_analysis_id
   AND ba.project_id = c.project_id
   AND ba.status = 'COMPLETED'
LEFT JOIN public.benchmark_submissions bs
    ON bs.benchmark_submission_id = ba.benchmark_submission_id
   AND bs.project_id = c.project_id
WHERE c.candidate_rank = 1;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM project_retention_backfill_candidates
        WHERE generation_request_id IS NULL
           OR benchmark_analysis_id IS NULL
           OR completed_at IS NULL
           OR platform_type IS NULL
    ) THEN
        RAISE EXCEPTION 'project retention backfill stopped: final generation, analysis, completed_at, or submission linkage is missing';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM project_retention_backfill_candidates
        WHERE platform_type NOT IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
    ) THEN
        RAISE EXCEPTION 'project retention backfill stopped: unsupported completed project submission platform exists';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM project_retention_backfill_candidates
        GROUP BY project_id
        HAVING count(*) <> 1
    ) THEN
        RAISE EXCEPTION 'project retention backfill stopped: candidate cardinality is not one row per project';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.projects
        WHERE status = 'COMPLETED'
          AND retention_status IS DISTINCT FROM 'PURGED'
          AND (
              CASE WHEN retention_analysis_id IS NULL THEN 1 ELSE 0 END
              + CASE WHEN retention_plan IS NULL THEN 1 ELSE 0 END
              + CASE WHEN retention_started_at IS NULL THEN 1 ELSE 0 END
              + CASE WHEN retention_expires_at IS NULL THEN 1 ELSE 0 END
          ) BETWEEN 1 AND 3
    ) THEN
        RAISE EXCEPTION 'project retention backfill stopped: partial retention snapshot exists';
    END IF;
END
$$;

UPDATE public.projects p
SET retention_analysis_id = c.benchmark_analysis_id,
    retention_plan = CASE
        WHEN EXISTS (
            SELECT 1
            FROM public.subscriptions s
            WHERE s.user_id = c.user_id
              AND s.product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
              AND s.service_start_at <= c.completed_at
              AND s.service_end_at > c.completed_at
        ) THEN 'PRO'
        ELSE 'BETA'
    END,
    retention_started_at = c.completed_at,
    retention_expires_at = c.completed_at + CASE
        WHEN EXISTS (
            SELECT 1
            FROM public.subscriptions s
            WHERE s.user_id = c.user_id
              AND s.product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
              AND s.service_start_at <= c.completed_at
              AND s.service_end_at > c.completed_at
        ) THEN INTERVAL '60 days'
        ELSE INTERVAL '30 days'
    END,
    retention_status = 'ACTIVE'
FROM project_retention_backfill_candidates c
WHERE p.project_id = c.project_id
  AND p.retention_analysis_id IS NULL;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM public.projects
        WHERE status = 'COMPLETED'
          AND retention_status IS DISTINCT FROM 'PURGED'
          AND (
              retention_analysis_id IS NULL
              OR retention_plan IS NULL
              OR retention_started_at IS NULL
              OR retention_expires_at IS NULL
              OR retention_status IS NULL
          )
    ) THEN
        RAISE EXCEPTION 'project retention backfill stopped: completed project snapshot remains incomplete';
    END IF;
END
$$;

COMMIT;
