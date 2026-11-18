-- Run with the API JDBC role before deploying an image that performs feedback withdrawal cleanup.
BEGIN READ ONLY;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '3s';
SET LOCAL statement_timeout = '5s';

DO $$
DECLARE
    feedback_table regclass := 'public.feedback_submissions'::regclass;
BEGIN
    IF NOT has_table_privilege(feedback_table, 'SELECT')
       OR NOT has_table_privilege(feedback_table, 'INSERT')
       OR NOT has_table_privilege(feedback_table, 'DELETE')
       OR row_security_active(feedback_table)
       OR NOT EXISTS (SELECT FROM pg_class WHERE oid = feedback_table AND relrowsecurity)
       OR EXISTS (
           SELECT FROM pg_roles
           WHERE rolname IN ('anon', 'authenticated', 'service_role')
             AND (has_any_column_privilege(oid, feedback_table, 'SELECT, INSERT, UPDATE, REFERENCES')
                  OR has_table_privilege(oid, feedback_table, 'DELETE, TRUNCATE, TRIGGER'))
       ) THEN
        RAISE EXCEPTION 'Feedback table requires an authorized direct JDBC role and disabled Data API access';
    END IF;
END $$;

-- Planning checks column names, user row lock permissions and conflict inference without executing writes.
EXPLAIN (COSTS OFF) SELECT 1 FROM public.users
    WHERE id = NULL::uuid AND status = 'ACTIVE' AND withdrawn_at IS NULL FOR UPDATE;
EXPLAIN (COSTS OFF) INSERT INTO public.feedback_submissions
    (id, user_id, category, areas, message, source_page, request_key, created_at)
    VALUES (NULL::uuid, NULL::uuid, NULL::varchar, NULL::text[], NULL::varchar, NULL::varchar,
            NULL::uuid, NULL::timestamptz)
    ON CONFLICT (user_id, request_key) DO NOTHING;
EXPLAIN (COSTS OFF) DELETE FROM public.feedback_submissions WHERE user_id = NULL::uuid;

COMMIT;
