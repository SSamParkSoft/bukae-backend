-- One-time cutover for the approved test/team-data reset.
-- Run manually with psql ON_ERROR_STOP=1 after stopping API/worker admission and
-- draining or cancelling old test workflows. No live provider call is made here.
-- Users, project results and ALL retention columns/triggers remain in place.
-- Re-running this reset fails closed instead of erasing new plan usage.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

DO $$
BEGIN
    IF to_regclass('public.plan_operations') IS NOT NULL
       OR to_regclass('public.plan_resource_grants') IS NOT NULL THEN
        RAISE EXCEPTION 'Unlimited plan schema already exists; refusing to reset plan usage';
    END IF;
END $$;

LOCK TABLE public.users, public.subscriptions, public.payment_transactions,
    public.billing_checkout_sessions, public.billing_payment_methods,
    public.billing_renewal_attempts, public.billing_webhook_events
    IN ACCESS EXCLUSIVE MODE;

-- Remove the only retained legacy guide-operation FK into the credit ledger.
-- This table is not a current execution producer; preserve its historical rows.
DO $$
BEGIN
    IF to_regclass('public.reference_guide_generation_operations') IS NOT NULL THEN
        ALTER TABLE public.reference_guide_generation_operations
            DROP COLUMN IF EXISTS credit_event_id;
        ALTER TABLE public.reference_guide_generation_operations
            DROP CONSTRAINT IF EXISTS ck_reference_guide_generation_state;
        ALTER TABLE public.reference_guide_generation_operations
            ADD CONSTRAINT ck_reference_guide_generation_state CHECK (
                project_id IS NOT NULL AND brief_version_id IS NOT NULL AND start_project_outbox_id IS NOT NULL
                AND (
                    (status = 'ADMISSION_PENDING' AND workflow_run_id IS NULL AND workflow_started_at IS NULL
                     AND generation_request_id IS NULL AND request_generation_outbox_id IS NULL)
                    OR (status IN ('WORKFLOW_STARTED', 'START_RECOVERY_REQUIRED')
                        AND workflow_run_id IS NOT NULL AND workflow_started_at IS NOT NULL
                        AND generation_request_id IS NULL AND request_generation_outbox_id IS NULL)
                    OR (status IN ('GENERATION_ENQUEUED', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')
                        AND workflow_run_id IS NOT NULL AND workflow_started_at IS NOT NULL
                        AND generation_request_id IS NOT NULL AND request_generation_outbox_id IS NOT NULL)
                ));
    END IF;
END $$;

DELETE FROM public.billing_webhook_events;
DELETE FROM public.billing_renewal_attempts;
DELETE FROM public.billing_payment_methods;
DELETE FROM public.billing_checkout_sessions;
DELETE FROM public.payment_transactions;

ALTER TABLE public.payment_transactions
    DROP COLUMN IF EXISTS top_up_purchase_id;
DROP TABLE IF EXISTS public.top_up_purchases;
DROP TABLE IF EXISTS public.subscription_periods;
DELETE FROM public.subscriptions;

DROP TABLE IF EXISTS public.credit_allocations;
DROP TABLE IF EXISTS public.user_credits;
DROP TABLE IF EXISTS public.credit_events;
DROP TABLE IF EXISTS public.credit_buckets;
DROP TABLE IF EXISTS public.credit_history;

ALTER TABLE public.subscriptions
    DROP COLUMN IF EXISTS monthly_credits,
    DROP COLUMN IF EXISTS period_count,
    DROP COLUMN IF EXISTS refund_per_period_krw,
    DROP COLUMN IF EXISTS refund_current_period_id,
    DROP COLUMN IF EXISTS refund_entitlement_end_at;
ALTER TABLE public.subscriptions
    DROP CONSTRAINT IF EXISTS ck_subscriptions_amounts;
ALTER TABLE public.subscriptions
    ADD CONSTRAINT ck_subscriptions_amounts CHECK (
        total_price_krw > 0 AND term_months > 0 AND service_end_at > service_start_at);

ALTER TABLE public.billing_renewal_attempts
    DROP COLUMN IF EXISTS renewal_monthly_credits,
    DROP COLUMN IF EXISTS renewal_period_count,
    DROP COLUMN IF EXISTS renewal_refund_per_period_krw;

ALTER TABLE public.payment_transactions
    DROP CONSTRAINT IF EXISTS ck_payment_transactions_product_code,
    DROP CONSTRAINT IF EXISTS ck_payment_transactions_settled_entitlement;
ALTER TABLE public.payment_transactions
    ADD CONSTRAINT ck_payment_transactions_product_code
        CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')),
    ADD CONSTRAINT ck_payment_transactions_settled_entitlement
        CHECK (status NOT IN ('PAID', 'REFUND_PENDING', 'REFUNDED') OR subscription_id IS NOT NULL);
ALTER TABLE public.billing_checkout_sessions
    DROP CONSTRAINT IF EXISTS ck_billing_checkout_sessions_product_code,
    DROP CONSTRAINT IF EXISTS ck_billing_checkout_sessions_flow;
ALTER TABLE public.billing_checkout_sessions
    ADD CONSTRAINT ck_billing_checkout_sessions_product_code
        CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')),
    ADD CONSTRAINT ck_billing_checkout_sessions_flow CHECK (flow = 'BILLING_AUTH');

ALTER TABLE public.users DROP COLUMN IF EXISTS beta_initial_grant_eligible;
ALTER TABLE public.users ADD COLUMN beta_trial_eligible boolean NOT NULL DEFAULT true;
UPDATE public.users SET grade = 'FREE', expired_at = NULL, auto_renewal = false,
    beta_trial_eligible = (status <> 'WITHDRAWN');
ALTER TABLE public.account_identity_tombstones DROP COLUMN IF EXISTS beta_granted;
ALTER TABLE public.benchmark_submissions
    DROP COLUMN IF EXISTS credit_tier,
    DROP COLUMN IF EXISTS analysis_credit_cost;
ALTER TABLE public.reference_analyses
    DROP COLUMN IF EXISTS credit_authorized,
    DROP COLUMN IF EXISTS prompt_unlocked_at,
    DROP COLUMN IF EXISTS report_unlocked_at;
ALTER TABLE public.common_reference_analyses
    DROP COLUMN IF EXISTS prompt_unlocked_at,
    DROP COLUMN IF EXISTS report_unlocked_at;

CREATE TABLE public.plan_operations (
    plan_operation_id uuid PRIMARY KEY,
    operation_id uuid,
    user_id uuid NOT NULL,
    operation_type varchar(30) NOT NULL,
    resource_type varchar(30) NOT NULL,
    resource_id uuid NOT NULL,
    status varchar(20) NOT NULL,
    access_basis varchar(20) NOT NULL,
    subscription_id uuid,
    idempotency_key varchar(200),
    admitted_at timestamp NOT NULL,
    completed_at timestamp,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT uk_plan_operations_operation UNIQUE (operation_id),
    CONSTRAINT uk_plan_operations_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_plan_operations_identity CHECK (
        (operation_id IS NOT NULL AND idempotency_key IS NULL)
        OR (operation_id IS NULL AND idempotency_key IS NOT NULL)),
    CONSTRAINT ck_plan_operations_type CHECK (operation_type IN (
        'REFERENCE_ANALYSIS', 'IDEATION', 'PROJECT_START', 'REFERENCE_TEMPLATE',
        'GENERATION', 'PLANNING', 'PROMPT_COPY', 'PDF_DOWNLOAD')),
    CONSTRAINT ck_plan_operations_resource CHECK (resource_type IN ('REFERENCE_ANALYSIS', 'IDEATION', 'PROJECT')),
    CONSTRAINT ck_plan_operations_status CHECK (status IN ('IN_FLIGHT', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_plan_operations_basis CHECK (access_basis IN ('BETA', 'PRO', 'RESOURCE_GRANT')),
    CONSTRAINT ck_plan_operations_subscription CHECK ((access_basis = 'PRO') = (subscription_id IS NOT NULL)),
    CONSTRAINT ck_plan_operations_beta CHECK (
        access_basis <> 'BETA' OR (operation_type = 'REFERENCE_ANALYSIS' AND resource_type = 'REFERENCE_ANALYSIS'))
);
CREATE INDEX idx_plan_operations_beta_count ON public.plan_operations (user_id, access_basis, operation_type, status);
CREATE INDEX idx_plan_operations_refund_use ON public.plan_operations (subscription_id, admitted_at);
CREATE INDEX idx_plan_operations_user_status ON public.plan_operations (user_id, status);

CREATE TABLE public.plan_resource_grants (
    plan_resource_grant_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    resource_type varchar(30) NOT NULL,
    resource_id uuid NOT NULL,
    source_subscription_id uuid NOT NULL,
    granted_at timestamp NOT NULL,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_plan_resource_grants_resource UNIQUE (user_id, resource_type, resource_id),
    CONSTRAINT ck_plan_resource_grants_type CHECK (resource_type IN ('REFERENCE_ANALYSIS', 'IDEATION', 'PROJECT'))
);
CREATE INDEX idx_plan_resource_grants_subscription ON public.plan_resource_grants (source_subscription_id);

-- Deliberately no FK to analysis/project/subscription: deleting a result must not
-- restore Beta quota or erase the retained access/paid-use evidence.
-- Backend-only tables: public API roles have no direct row access.
ALTER TABLE public.plan_operations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.plan_resource_grants ENABLE ROW LEVEL SECURITY;
COMMIT;
