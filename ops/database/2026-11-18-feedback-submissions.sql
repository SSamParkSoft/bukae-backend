-- Apply before deploying code that includes feedback in account withdrawal cleanup.
-- The existing backend JDBC role must own this table or have equivalent RLS access.
BEGIN;
SET LOCAL lock_timeout = '3s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE IF NOT EXISTS public.feedback_submissions (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    category varchar(32) NOT NULL CHECK (category IN ('BUG', 'IMPROVEMENT', 'FEATURE_REQUEST', 'OTHER')),
    areas text[] NOT NULL CHECK (
        array_ndims(areas) = 1
        AND cardinality(areas) BETWEEN 1 AND 6
        AND array_position(areas, NULL) IS NULL
        AND areas <@ ARRAY['REFERENCE', 'PLANNING', 'PROJECTS', 'ACCOUNT_BILLING', 'CONNECTED_APPS', 'OTHER']
    ),
    message varchar(300) CHECK (message <> ''),
    source_page varchar(32) NOT NULL CHECK (
        source_page IN ('HOME', 'REFERENCE', 'ANALYSIS', 'PLANNING', 'PROJECTS', 'MY_PAGE', 'PRICING', 'OTHER')
    ),
    request_key uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_feedback_user_request UNIQUE (user_id, request_key),
    CONSTRAINT ck_feedback_other_message CHECK (
        (category <> 'OTHER' AND NOT ('OTHER' = ANY(areas))) OR message IS NOT NULL
    )
);

CREATE INDEX IF NOT EXISTS ix_feedback_created_at ON public.feedback_submissions (created_at DESC);
CREATE INDEX IF NOT EXISTS ix_feedback_category_created_at ON public.feedback_submissions (category, created_at DESC);

-- Direct JDBC only. Revoke legacy Supabase default grants, including the RLS-bypassing Data API role.
ALTER TABLE public.feedback_submissions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.feedback_submissions FROM PUBLIC;
DO $$
DECLARE
    api_role text;
BEGIN
    FOR api_role IN SELECT rolname FROM pg_roles WHERE rolname IN ('anon', 'authenticated', 'service_role')
    LOOP
        EXECUTE format('REVOKE ALL ON TABLE public.feedback_submissions FROM %I', api_role);
    END LOOP;
END $$;

COMMIT;
