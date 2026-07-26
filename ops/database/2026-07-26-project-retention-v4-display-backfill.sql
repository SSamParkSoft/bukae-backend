-- Query Editor compatible, field-level fail-closed display backfill.
-- The target set is captured and locked at the start of this single statement.
-- New completions are handled by the compatibility writer and are not hardcoded to a row count.
DO $project_retention_v4_display_backfill$
DECLARE
    target_count integer;
BEGIN
    DROP TABLE IF EXISTS pg_temp.project_retention_v4_display_targets;
    DROP TABLE IF EXISTS pg_temp.project_retention_v4_display_candidates;

    CREATE TEMP TABLE project_retention_v4_display_targets (
        project_id uuid PRIMARY KEY
    ) ON COMMIT PRESERVE ROWS;

    WITH locked AS MATERIALIZED (
        SELECT p.project_id
        FROM public.projects p
        WHERE p.retention_status = 'ACTIVE'
          AND (
              p.retention_display_main_text IS NULL
              OR p.retention_display_thumbnail_storage_key IS NULL
          )
        ORDER BY p.project_id
        FOR UPDATE
    )
    INSERT INTO project_retention_v4_display_targets(project_id)
    SELECT project_id
    FROM locked;

    SELECT count(*)
    INTO target_count
    FROM project_retention_v4_display_targets;
    RAISE NOTICE 'project retention v4 display target_count=%', target_count;

    CREATE TEMP TABLE project_retention_v4_display_candidates ON COMMIT PRESERVE ROWS AS
    WITH exact AS (
        SELECT
            t.project_id,
            p.user_id,
            p.retention_source_generation_request_id,
            gr.generation_request_id,
            gr.completed_at AS generation_completed_at,
            gr.benchmark_analysis_id,
            ba.benchmark_analysis_id AS exact_analysis_id,
            ba.completed_at AS analysis_completed_at,
            ba.analysis_raw_payload,
            CASE
                WHEN gr.completed_at IS NOT NULL
                 AND ba.benchmark_analysis_id IS NOT NULL
                 AND ba.completed_at IS NOT NULL
                THEN NULLIF(
                    regexp_replace(
                        btrim(
                            ba.analysis_raw_payload
                              -> 'normalized_analysis_tabs'
                              -> 'thumbnail'
                              ->> 'mainText'
                        ),
                        '[[:space:]]+', ' ', 'g'
                    ),
                    ''
                )
                ELSE NULL
            END AS normalized_main_text
        FROM project_retention_v4_display_targets t
        JOIN public.projects p
          ON p.project_id = t.project_id
        LEFT JOIN public.generation_requests gr
          ON gr.generation_request_id = p.retention_source_generation_request_id
         AND gr.project_id = p.project_id
        LEFT JOIN public.benchmark_analyses ba
          ON ba.benchmark_analysis_id = gr.benchmark_analysis_id
         AND ba.project_id = p.project_id
    ),
    key_candidates AS (
        SELECT
            e.project_id,
            e.user_id,
            NULLIF(btrim(v.storage_key), '') AS storage_key
        FROM exact e
        CROSS JOIN LATERAL (
            VALUES
                (e.analysis_raw_payload
                    -> 'normalized_analysis_tabs' -> 'thumbnail' ->> 'storageKey'),
                (e.analysis_raw_payload
                    -> 'normalized_analysis_tabs' -> 'thumbnail' ->> 'storage_key'),
                (e.analysis_raw_payload
                    -> 'normalized_analysis_tabs' -> 'source' -> 'metadata'
                    ->> 'thumbnail_storage_key'),
                (e.analysis_raw_payload
                    -> 'benchmark_assets' -> 'thumbnail' ->> 'storageKey'),
                (e.analysis_raw_payload
                    -> 'benchmark_assets' -> 'thumbnail' ->> 'storage_key')
        ) v(storage_key)
        WHERE NULLIF(btrim(v.storage_key), '') IS NOT NULL
    ),
    key_stats AS (
        SELECT
            e.project_id,
            count(DISTINCT k.storage_key) AS candidate_key_count,
            count(DISTINCT k.storage_key) FILTER (
                WHERE k.storage_key LIKE
                    'users/' || e.user_id::text || '/projects/' || e.project_id::text || '/%'
            ) AS valid_project_scoped_key_count,
            count(DISTINCT k.storage_key) FILTER (
                WHERE k.storage_key LIKE
                    'users/' || e.user_id::text || '/projects/' || e.project_id::text || '/%'
                  AND EXISTS (
                      SELECT 1
                      FROM storage.objects o
                      WHERE o.bucket_id = 'bukae-project-artifacts'
                        AND o.name = k.storage_key
                  )
            ) AS existing_project_scoped_key_count,
            min(k.storage_key) FILTER (
                WHERE k.storage_key LIKE
                    'users/' || e.user_id::text || '/projects/' || e.project_id::text || '/%'
            ) AS only_project_scoped_key
        FROM exact e
        LEFT JOIN key_candidates k
          ON k.project_id = e.project_id
        GROUP BY e.project_id
    )
    SELECT
        e.project_id,
        e.generation_request_id,
        e.normalized_main_text,
        CASE
            WHEN s.candidate_key_count = 1
             AND s.valid_project_scoped_key_count = 1
             AND s.existing_project_scoped_key_count = 1
            THEN s.only_project_scoped_key
            ELSE NULL
        END AS deterministic_thumbnail_storage_key
    FROM exact e
    JOIN key_stats s
      ON s.project_id = e.project_id;

    UPDATE public.projects p
    SET retention_display_main_text = COALESCE(
            p.retention_display_main_text,
            c.normalized_main_text
        ),
        retention_display_thumbnail_storage_key = COALESCE(
            p.retention_display_thumbnail_storage_key,
            c.deterministic_thumbnail_storage_key
        )
    FROM project_retention_v4_display_candidates c
    WHERE p.project_id = c.project_id
      AND p.retention_status = 'ACTIVE'
      AND p.retention_source_generation_request_id = c.generation_request_id;

    IF EXISTS (
        SELECT 1
        FROM public.projects p
        JOIN project_retention_v4_display_candidates c
          ON c.project_id = p.project_id
        WHERE p.retention_display_thumbnail_storage_key IS NOT NULL
          AND (
              p.retention_display_thumbnail_storage_key NOT LIKE
                  'users/' || p.user_id::text || '/projects/' || p.project_id::text || '/%'
              OR NOT EXISTS (
                  SELECT 1
                  FROM storage.objects o
                  WHERE o.bucket_id = 'bukae-project-artifacts'
                    AND o.name = p.retention_display_thumbnail_storage_key
              )
          )
    ) THEN
        RAISE EXCEPTION 'project retention v4 display backfill stopped: stored thumbnail snapshot is invalid';
    END IF;

    DROP TABLE project_retention_v4_display_candidates;
    DROP TABLE project_retention_v4_display_targets;
END
$project_retention_v4_display_backfill$;
