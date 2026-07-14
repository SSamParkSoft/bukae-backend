-- Phase 2A credit policy v1 schema -> Phase 2B reservation ledger upgrade.
-- Run once before deploying an application configured with ddl-auto=validate.
BEGIN;
SET LOCAL lock_timeout = '5s';

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='credit_buckets' AND column_name='original_amount') THEN
        ALTER TABLE public.credit_buckets RENAME COLUMN original_amount TO granted_amount;
        ALTER TABLE public.credit_buckets RENAME COLUMN remaining_amount TO available_amount;
        ALTER TABLE public.credit_buckets ADD COLUMN reserved_amount bigint NOT NULL DEFAULT 0;
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='credit_events' AND column_name='amount') THEN
        ALTER TABLE public.credit_events RENAME COLUMN amount TO requested_amount;
        ALTER TABLE public.credit_events
            ADD COLUMN status varchar(30),
            ADD COLUMN committed_amount bigint,
            ADD COLUMN released_amount bigint,
            ADD COLUMN settlement_reason varchar(30),
            ADD COLUMN stale_after_at timestamp without time zone,
            ADD COLUMN settled_at timestamp without time zone,
            ADD COLUMN version bigint NOT NULL DEFAULT 0,
            ADD COLUMN updated_at timestamp without time zone;
        UPDATE public.credit_events
        SET status='SETTLED', committed_amount=requested_amount, released_amount=0,
            settlement_reason='SUCCESS', settled_at=created_at, updated_at=created_at;
        ALTER TABLE public.credit_events
            ALTER COLUMN status SET NOT NULL,
            ALTER COLUMN committed_amount SET NOT NULL,
            ALTER COLUMN released_amount SET NOT NULL,
            ALTER COLUMN updated_at SET NOT NULL;
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='credit_allocations' AND column_name='amount') THEN
        ALTER TABLE public.credit_allocations RENAME COLUMN amount TO allocated_amount;
        ALTER TABLE public.credit_allocations
            ADD COLUMN committed_amount bigint,
            ADD COLUMN released_amount bigint NOT NULL DEFAULT 0,
            ADD COLUMN version bigint NOT NULL DEFAULT 0,
            ADD COLUMN updated_at timestamp without time zone;
        UPDATE public.credit_allocations
        SET committed_amount=allocated_amount, updated_at=created_at;
        ALTER TABLE public.credit_allocations
            ALTER COLUMN committed_amount SET NOT NULL,
            ALTER COLUMN updated_at SET NOT NULL;
    END IF;
END
$$;

ALTER TABLE public.credit_buckets DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts;
ALTER TABLE public.credit_events DROP CONSTRAINT IF EXISTS ck_credit_events_type;
ALTER TABLE public.credit_events DROP CONSTRAINT IF EXISTS ck_credit_events_amount;
ALTER TABLE public.credit_allocations DROP CONSTRAINT IF EXISTS ck_credit_allocations_amount;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='ck_credit_buckets_amounts_v2') THEN
        ALTER TABLE public.credit_buckets ADD CONSTRAINT ck_credit_buckets_amounts_v2
            CHECK (granted_amount > 0 AND available_amount >= 0 AND reserved_amount >= 0
                AND available_amount + reserved_amount <= granted_amount);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='ck_credit_events_type_v2') THEN
        ALTER TABLE public.credit_events ADD CONSTRAINT ck_credit_events_type_v2
            CHECK (event_type IN ('GRANT','RESERVATION','USE','SYSTEM_REFUND','PURCHASE_REFUND','EXPIRY','ADMIN_ADJUSTMENT'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='ck_credit_events_status_v2') THEN
        ALTER TABLE public.credit_events ADD CONSTRAINT ck_credit_events_status_v2
            CHECK (status IN ('RESERVED','PARTIALLY_SETTLED','SETTLED'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='ck_credit_events_amounts_v2') THEN
        ALTER TABLE public.credit_events ADD CONSTRAINT ck_credit_events_amounts_v2
            CHECK (requested_amount > 0 AND committed_amount >= 0 AND released_amount >= 0
                AND committed_amount + released_amount <= requested_amount);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='ck_credit_allocations_amounts_v2') THEN
        ALTER TABLE public.credit_allocations ADD CONSTRAINT ck_credit_allocations_amounts_v2
            CHECK (allocated_amount > 0 AND committed_amount >= 0 AND released_amount >= 0
                AND committed_amount + released_amount <= allocated_amount);
    END IF;
END
$$;

CREATE INDEX IF NOT EXISTS idx_credit_buckets_fifo_v2
    ON public.credit_buckets (user_id, bucket_type, expires_at, granted_at)
    WHERE available_amount > 0;
CREATE INDEX IF NOT EXISTS idx_credit_events_reference
    ON public.credit_events (reference_id, event_type);
CREATE INDEX IF NOT EXISTS idx_credit_events_stale
    ON public.credit_events (status, stale_after_at);

DO $$
DECLARE required_count integer;
BEGIN
    SELECT count(*) INTO required_count
    FROM information_schema.columns
    WHERE table_schema='public' AND (
      (table_name='credit_buckets' AND column_name IN ('granted_amount','available_amount','reserved_amount')) OR
      (table_name='credit_events' AND column_name IN ('requested_amount','committed_amount','released_amount','status','stale_after_at','settled_at','version','updated_at')) OR
      (table_name='credit_allocations' AND column_name IN ('allocated_amount','committed_amount','released_amount','version','updated_at')));
    IF required_count <> 16 THEN
        RAISE EXCEPTION 'Phase2B credit schema validation failed: expected 16 lifecycle columns, found %', required_count;
    END IF;
END
$$;
COMMIT;
