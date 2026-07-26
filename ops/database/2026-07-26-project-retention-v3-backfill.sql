-- Query Editor compatible, fail-closed backfill.
-- The complete candidate/validation/update/final-validation sequence is one DO
-- statement, so Supabase statement boundaries cannot commit a partial update.
-- Platform comes only from the exact final generation request or its exact
-- linked analysis submission. No latest-analysis, URL, or updated_at fallback.

DO $project_retention_v3_backfill$
DECLARE
    completed_projects_without_candidates integer;
BEGIN
    PERFORM set_config('lock_timeout', '5s', true);

    DROP TABLE IF EXISTS pg_temp.project_retention_v3_candidates;

    CREATE TEMP TABLE project_retention_v3_candidates ON COMMIT PRESERVE ROWS AS
    WITH ranked AS (
        SELECT
            p.project_id,
            p.user_id,
            gv.generation_request_id AS view_generation_request_id,
            gr.generation_request_id,
            gr.completed_at AS generation_completed_at,
            gr.platform_type AS generation_platform_type,
            gr.benchmark_analysis_id,
            ba.benchmark_analysis_id AS exact_analysis_id,
            bs.platform_type AS exact_analysis_platform_type,
            ROW_NUMBER() OVER (
                PARTITION BY p.project_id
                ORDER BY gr.completed_at DESC NULLS LAST,
                         gr.generation_request_id DESC
            ) AS candidate_rank
        FROM public.projects p
        LEFT JOIN public.generation_views gv
            ON gv.project_id = p.project_id
           AND gv.generation_status = 'COMPLETED'
        LEFT JOIN public.generation_requests gr
            ON gr.generation_request_id = gv.generation_request_id
           AND gr.project_id = p.project_id
           AND gr.status = 'COMPLETED'
        LEFT JOIN public.benchmark_analyses ba
            ON ba.benchmark_analysis_id = gr.benchmark_analysis_id
           AND ba.project_id = p.project_id
           AND ba.status = 'COMPLETED'
        LEFT JOIN public.benchmark_submissions bs
            ON bs.benchmark_submission_id = ba.benchmark_submission_id
           AND bs.project_id = p.project_id
        WHERE p.status = 'COMPLETED'
          AND p.retention_status IS DISTINCT FROM 'PURGED'
    )
    SELECT
        r.project_id,
        r.user_id,
        r.generation_request_id,
        r.generation_completed_at,
        r.generation_platform_type,
        r.benchmark_analysis_id,
        r.exact_analysis_id,
        r.exact_analysis_platform_type,
        CASE
            WHEN r.generation_platform_type IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
                THEN r.generation_platform_type
            WHEN r.generation_platform_type IS NULL
             AND r.exact_analysis_platform_type IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
                THEN r.exact_analysis_platform_type
            ELSE NULL
        END AS resolved_platform_type
    FROM ranked r
    WHERE r.candidate_rank = 1;

    SELECT count(*)
    INTO completed_projects_without_candidates
    FROM public.projects p
    LEFT JOIN project_retention_v3_candidates c
        ON c.project_id = p.project_id
    WHERE p.status = 'COMPLETED'
      AND p.retention_status IS DISTINCT FROM 'PURGED'
      AND c.project_id IS NULL;

    IF completed_projects_without_candidates > 0 THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: completed project has no final generation candidate';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM project_retention_v3_candidates
        WHERE generation_request_id IS NULL
           OR generation_completed_at IS NULL
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: exact final generation request or completed_at is missing';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM project_retention_v3_candidates
        WHERE generation_platform_type IS NOT NULL
          AND generation_platform_type NOT IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: unsupported explicit generation platform exists';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM project_retention_v3_candidates
        WHERE exact_analysis_platform_type IS NOT NULL
          AND exact_analysis_platform_type NOT IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: unsupported exact linked analysis platform exists';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM project_retention_v3_candidates
        WHERE generation_platform_type IS NOT NULL
          AND exact_analysis_platform_type IS NOT NULL
          AND generation_platform_type <> exact_analysis_platform_type
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: explicit generation platform conflicts with exact linked analysis platform';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.projects p
        JOIN project_retention_v3_candidates c
          ON c.project_id = p.project_id
        WHERE p.platform_type IS NOT NULL
          AND c.resolved_platform_type IS NOT NULL
          AND p.platform_type <> c.resolved_platform_type
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: existing project platform snapshot conflicts with final generation evidence';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.projects
        WHERE status = 'COMPLETED'
          AND retention_status IS DISTINCT FROM 'PURGED'
          AND retention_source_generation_request_id IS NULL
          AND (
              retention_analysis_id IS NOT NULL
              OR retention_plan IS NOT NULL
              OR retention_started_at IS NOT NULL
              OR retention_expires_at IS NOT NULL
              OR retention_platform_type IS NOT NULL
          )
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: incompatible v1 partial or unscoped retention snapshot exists';
    END IF;

    UPDATE public.projects p
    SET retention_source_generation_request_id = c.generation_request_id,
        platform_type = COALESCE(p.platform_type, c.resolved_platform_type),
        retention_platform_type = c.resolved_platform_type,
        retention_analysis_id = c.exact_analysis_id,
        retention_plan = CASE
            WHEN c.resolved_platform_type IS NULL THEN NULL
            WHEN EXISTS (
                SELECT 1
                FROM public.subscriptions s
                WHERE s.user_id = c.user_id
                  AND s.product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
                  AND s.service_start_at <= c.generation_completed_at
                  AND s.service_end_at > c.generation_completed_at
            ) THEN 'PRO'
            ELSE 'BETA'
        END,
        retention_started_at = c.generation_completed_at,
        retention_expires_at = CASE
            WHEN c.resolved_platform_type IS NULL THEN NULL
            WHEN EXISTS (
                SELECT 1
                FROM public.subscriptions s
                WHERE s.user_id = c.user_id
                  AND s.product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
                  AND s.service_start_at <= c.generation_completed_at
                  AND s.service_end_at > c.generation_completed_at
            ) THEN c.generation_completed_at + INTERVAL '60 days'
            ELSE c.generation_completed_at + INTERVAL '30 days'
        END,
        retention_status = CASE
            WHEN c.resolved_platform_type IS NULL THEN 'LEGACY_EXEMPT'
            ELSE 'ACTIVE'
        END
    FROM project_retention_v3_candidates c
    WHERE p.project_id = c.project_id
      AND p.retention_source_generation_request_id IS NULL;

    IF EXISTS (
        SELECT 1
        FROM public.projects
        WHERE status = 'COMPLETED'
          AND retention_status IS DISTINCT FROM 'PURGED'
          AND (
              retention_source_generation_request_id IS NULL
              OR retention_started_at IS NULL
              OR retention_status IS NULL
              OR (
                  retention_status = 'ACTIVE'
                  AND (
                      retention_platform_type IS NULL
                      OR retention_plan IS NULL
                      OR retention_expires_at IS NULL
                  )
              )
              OR (
                  retention_status = 'LEGACY_EXEMPT'
                  AND (
                      retention_platform_type IS NOT NULL
                      OR retention_plan IS NOT NULL
                      OR retention_expires_at IS NOT NULL
                  )
              )
          )
    ) THEN
        RAISE EXCEPTION 'project retention v3 backfill stopped: completed project snapshot remains incomplete';
    END IF;

    DROP TABLE project_retention_v3_candidates;
END
$project_retention_v3_backfill$;
