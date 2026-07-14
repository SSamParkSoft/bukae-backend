BEGIN;
SET LOCAL lock_timeout = '5s';

ALTER TABLE public.subscriptions
    ADD COLUMN IF NOT EXISTS cancel_requested_at timestamp(6),
    ADD COLUMN IF NOT EXISTS ended_at timestamp(6),
    ADD COLUMN IF NOT EXISTS refund_requested_at timestamp(6),
    ADD COLUMN IF NOT EXISTS refund_attempt_id uuid,
    ADD COLUMN IF NOT EXISTS refund_amount_krw bigint,
    ADD COLUMN IF NOT EXISTS refund_review_reason varchar(255),
    ADD COLUMN IF NOT EXISTS refund_current_period_id uuid,
    ADD COLUMN IF NOT EXISTS refund_entitlement_end_at timestamp(6),
    ADD COLUMN IF NOT EXISTS refund_provider_status varchar(30),
    ADD COLUMN IF NOT EXISTS refund_previous_status varchar(30);

ALTER TABLE public.subscription_periods
    ADD COLUMN IF NOT EXISTS granted_at timestamp(6),
    ADD COLUMN IF NOT EXISTS used_at timestamp(6),
    ADD COLUMN IF NOT EXISTS refunded_at timestamp(6),
    ADD COLUMN IF NOT EXISTS refund_attempt_id uuid,
    ADD COLUMN IF NOT EXISTS refund_previous_status varchar(30);

UPDATE public.subscription_periods SET granted_at = COALESCE(granted_at, period_start_at)
WHERE status IN ('GRANTED','USED') AND granted_at IS NULL;

DROP INDEX IF EXISTS public.uk_subscriptions_user_active;
CREATE UNIQUE INDEX uk_subscriptions_user_active ON public.subscriptions (user_id)
WHERE status IN ('ACTIVE','CANCEL_SCHEDULED','REFUND_PENDING','REVIEW_REQUIRED');

ALTER TABLE public.subscriptions
    DROP CONSTRAINT IF EXISTS ck_subscriptions_status,
    DROP CONSTRAINT IF EXISTS ck_subscriptions_refund_state,
    DROP CONSTRAINT IF EXISTS ck_subscriptions_refund_provider_status;
ALTER TABLE public.subscriptions
    ADD CONSTRAINT ck_subscriptions_status CHECK (
        status IN ('ACTIVE','CANCEL_SCHEDULED','REFUND_PENDING','REVIEW_REQUIRED','ENDED','REFUNDED')),
    ADD CONSTRAINT ck_subscriptions_refund_state CHECK (
        status NOT IN ('REFUND_PENDING','REVIEW_REQUIRED') OR
        (refund_attempt_id IS NOT NULL AND refund_amount_krw > 0 AND refund_requested_at IS NOT NULL
         AND refund_provider_status IS NOT NULL)),
    ADD CONSTRAINT ck_subscriptions_refund_provider_status CHECK (
        refund_provider_status IS NULL OR refund_provider_status IN
            ('PREPARED','CALL_STARTED','SUCCEEDED','FAILED','UNKNOWN'));

ALTER TABLE public.subscription_periods
    DROP CONSTRAINT IF EXISTS ck_subscription_periods_status,
    DROP CONSTRAINT IF EXISTS ck_subscription_periods_refund_state;
ALTER TABLE public.subscription_periods
    ADD CONSTRAINT ck_subscription_periods_status CHECK (
        status IN ('SCHEDULED','GRANTED','USED','REFUND_PENDING','REVIEW_REQUIRED','REFUNDED')),
    ADD CONSTRAINT ck_subscription_periods_refund_state CHECK (
        status NOT IN ('REFUND_PENDING','REVIEW_REQUIRED') OR refund_attempt_id IS NOT NULL);

ALTER TABLE public.credit_events
    DROP CONSTRAINT IF EXISTS ck_credit_events_type,
    DROP CONSTRAINT IF EXISTS ck_credit_events_type_v2;
ALTER TABLE public.credit_events ADD CONSTRAINT ck_credit_events_type_v2 CHECK (
    event_type IN ('GRANT','RESERVATION','USE','SYSTEM_REFUND','PURCHASE_REFUND',
                   'SUBSCRIPTION_REFUND','EXPIRY','ADMIN_ADJUSTMENT'));

ALTER TABLE public.credit_history DROP CONSTRAINT IF EXISTS ck_credit_history_type;
ALTER TABLE public.credit_history ADD CONSTRAINT ck_credit_history_type CHECK (
    type IN ('CHARGE','USE','EVENT','REFUND','PURCHASE_REFUND','SUBSCRIPTION_REFUND','ADMIN'));

CREATE INDEX IF NOT EXISTS idx_subscriptions_cancel_end_keyset
    ON public.subscriptions (service_end_at, subscription_id) WHERE status = 'CANCEL_SCHEDULED';
CREATE INDEX IF NOT EXISTS idx_subscriptions_refund_reconciliation
    ON public.subscriptions (refund_requested_at, subscription_id)
    WHERE status IN ('REFUND_PENDING','REVIEW_REQUIRED');
CREATE INDEX IF NOT EXISTS idx_subscription_periods_refund_attempt
    ON public.subscription_periods (refund_attempt_id, subscription_period_id)
    WHERE status IN ('REFUND_PENDING','REVIEW_REQUIRED');
CREATE INDEX IF NOT EXISTS idx_credit_events_user_reservation_time
    ON public.credit_events (user_id, created_at, event_id) WHERE event_type = 'RESERVATION';

DO $$
BEGIN
    IF (SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='subscriptions'
        AND column_name IN ('cancel_requested_at','ended_at','refund_requested_at','refund_attempt_id',
                            'refund_amount_krw','refund_review_reason','refund_current_period_id',
                            'refund_entitlement_end_at','refund_provider_status','refund_previous_status')) <> 10 THEN
        RAISE EXCEPTION 'Phase3D subscription columns are incomplete';
    END IF;
    IF (SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='subscription_periods'
        AND column_name IN ('granted_at','used_at','refunded_at','refund_attempt_id','refund_previous_status')) <> 5 THEN
        RAISE EXCEPTION 'Phase3D period columns are incomplete';
    END IF;
    IF (SELECT count(*) FROM pg_constraint WHERE conname IN (
        'ck_subscriptions_status','ck_subscriptions_refund_state',
        'ck_subscriptions_refund_provider_status',
        'ck_subscription_periods_status','ck_subscription_periods_refund_state',
        'ck_credit_events_type_v2','ck_credit_history_type')) <> 7 THEN
        RAISE EXCEPTION 'Phase3D constraints are incomplete';
    END IF;
    IF (SELECT count(*) FROM pg_indexes WHERE schemaname='public' AND indexname IN (
        'uk_subscriptions_user_active','idx_subscriptions_cancel_end_keyset',
        'idx_subscriptions_refund_reconciliation','idx_subscription_periods_refund_attempt',
        'idx_credit_events_user_reservation_time')) <> 5 THEN
        RAISE EXCEPTION 'Phase3D indexes are incomplete';
    END IF;
END $$;

COMMIT;
