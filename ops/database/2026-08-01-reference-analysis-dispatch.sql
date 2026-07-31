-- Forward-only additive Reference dispatch schema.
-- Apply manually only after isolated PostgreSQL verification and separate user approval.
BEGIN;

SET LOCAL lock_timeout = '5s';

CREATE TABLE IF NOT EXISTS public.reference_analysis_dispatches (
    reference_analysis_dispatch_id uuid PRIMARY KEY,
    reference_analysis_id uuid NOT NULL
        REFERENCES public.reference_analyses(reference_analysis_id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES public.users(id),
    idempotency_key varchar(128) NOT NULL,
    request_hash varchar(64) NOT NULL,
    workflow_id varchar(200) NOT NULL,
    workflow_input jsonb NOT NULL,
    status varchar(40) NOT NULL DEFAULT 'PENDING',
    attempt_count integer NOT NULL DEFAULT 0,
    next_attempt_at timestamp NOT NULL,
    lease_expires_at timestamp,
    last_run_id varchar(100),
    dispatched_at timestamp,
    last_error text,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_reference_analysis_dispatch_reference UNIQUE (reference_analysis_id),
    CONSTRAINT uk_reference_analysis_dispatch_workflow UNIQUE (workflow_id),
    CONSTRAINT uk_reference_analysis_dispatch_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_reference_analysis_dispatch_status CHECK (
        status IN ('PENDING','DISPATCHING','DISPATCHED','FAILED','DEAD_LETTERED','EXPIRED')
    ),
    CONSTRAINT ck_reference_analysis_dispatch_attempt CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_reference_analysis_dispatch_due
    ON public.reference_analysis_dispatches (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_reference_analysis_dispatch_lease
    ON public.reference_analysis_dispatches (status, lease_expires_at);

COMMIT;
