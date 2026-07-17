-- Additive account withdrawal lifecycle schema.
-- Apply only after the read-only schema gate; never run against Supabase from tests.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS withdrawn_at timestamptz,
    ADD COLUMN IF NOT EXISTS anonymized_at timestamptz,
    ADD COLUMN IF NOT EXISTS access_revoked_at timestamptz,
    ADD COLUMN IF NOT EXISTS beta_initial_grant_eligible boolean NOT NULL DEFAULT true;

CREATE TABLE IF NOT EXISTS public.account_identity_tombstones (
    tombstone_id uuid PRIMARY KEY,
    provider varchar(20) NOT NULL,
    provider_subject_hash varchar(64) NOT NULL,
    withdrawn_user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    beta_granted boolean NOT NULL,
    retention_until timestamptz,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uk_account_identity_tombstones_identity
        UNIQUE (provider, provider_subject_hash)
);

CREATE TABLE IF NOT EXISTS public.account_withdrawal_cleanups (
    cleanup_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    status varchar(30) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL,
    processing_started_at timestamptz,
    claim_token uuid,
    last_error text,
    completed_at timestamptz,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uk_account_withdrawal_cleanups_user UNIQUE (user_id),
    CONSTRAINT ck_account_withdrawal_cleanups_status CHECK (
        status IN ('PENDING', 'PROCESSING', 'RETRYABLE_FAILED', 'REVIEW_REQUIRED', 'COMPLETED')
    ),
    CONSTRAINT ck_account_withdrawal_cleanups_claim CHECK (
        (status = 'PROCESSING' AND processing_started_at IS NOT NULL AND claim_token IS NOT NULL)
        OR
        (status <> 'PROCESSING' AND processing_started_at IS NULL AND claim_token IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_account_withdrawal_cleanups_due
    ON public.account_withdrawal_cleanups (status, next_attempt_at, cleanup_id);

ALTER TABLE public.credit_events
    DROP CONSTRAINT IF EXISTS ck_credit_events_type,
    DROP CONSTRAINT IF EXISTS ck_credit_events_type_v2;

ALTER TABLE public.credit_events
    ADD CONSTRAINT ck_credit_events_type_v2 CHECK (
        event_type IN (
            'GRANT', 'RESERVATION', 'USE', 'SYSTEM_REFUND', 'PURCHASE_REFUND',
            'SUBSCRIPTION_REFUND', 'EXPIRY', 'ADMIN_ADJUSTMENT', 'ACCOUNT_WITHDRAWAL'
        )
    );

ALTER TABLE public.credit_history
    DROP CONSTRAINT IF EXISTS ck_credit_history_type,
    DROP CONSTRAINT IF EXISTS credit_history_type_check;

ALTER TABLE public.credit_history
    ADD CONSTRAINT ck_credit_history_type CHECK (
        type IN ('CHARGE', 'USE', 'EVENT', 'REFUND', 'PURCHASE_REFUND',
                 'SUBSCRIPTION_REFUND', 'ADMIN', 'ACCOUNT_WITHDRAWAL')
    );

COMMIT;
