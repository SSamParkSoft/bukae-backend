-- Phase 3C follow-up: durable top-up refund hold and reconciliation states.
BEGIN;
SET LOCAL lock_timeout = '5s';

ALTER TABLE public.credit_buckets
    ADD COLUMN IF NOT EXISTS refund_held_amount bigint NOT NULL DEFAULT 0;
ALTER TABLE public.credit_buckets
    DROP CONSTRAINT IF EXISTS credit_buckets_check,
    DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts,
    DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts_phase3c;
ALTER TABLE public.credit_buckets
    ADD CONSTRAINT ck_credit_buckets_amounts_phase3c CHECK (
        granted_amount > 0 AND available_amount >= 0 AND reserved_amount >= 0
        AND refund_held_amount >= 0
        AND available_amount + reserved_amount + refund_held_amount <= granted_amount);

ALTER TABLE public.top_up_purchases
    ADD COLUMN IF NOT EXISTS refund_requested_at timestamp without time zone,
    ADD COLUMN IF NOT EXISTS refund_attempt_id uuid,
    ADD COLUMN IF NOT EXISTS review_reason varchar(255);
ALTER TABLE public.top_up_purchases
    DROP CONSTRAINT IF EXISTS top_up_purchases_status_check,
    DROP CONSTRAINT IF EXISTS ck_top_up_purchases_status,
    DROP CONSTRAINT IF EXISTS ck_top_up_purchases_timestamps;
ALTER TABLE public.top_up_purchases
    ADD CONSTRAINT ck_top_up_purchases_status CHECK (
        status IN ('CREATED','PAID','REFUND_PENDING','REFUNDED','FAILED','REVIEW_REQUIRED')),
    ADD CONSTRAINT ck_top_up_purchases_timestamps CHECK (
        (status <> 'REFUNDED' AND refunded_at IS NULL)
        OR (status = 'REFUNDED' AND refunded_at IS NOT NULL));

CREATE INDEX IF NOT EXISTS idx_top_up_purchases_refund_reconciliation
    ON public.top_up_purchases (updated_at, purchase_id)
    WHERE status IN ('REFUND_PENDING','REVIEW_REQUIRED');

DO $$
DECLARE purchase_column_count integer;
DECLARE held_column_count integer;
DECLARE constraint_count integer;
BEGIN
    SELECT count(*) INTO purchase_column_count
    FROM information_schema.columns
    WHERE table_schema='public' AND table_name='top_up_purchases'
      AND ((column_name='refund_requested_at' AND data_type='timestamp without time zone' AND is_nullable='YES')
        OR (column_name='refund_attempt_id' AND data_type='uuid' AND is_nullable='YES')
        OR (column_name='review_reason' AND data_type='character varying' AND character_maximum_length=255 AND is_nullable='YES'));
    SELECT count(*) INTO held_column_count
    FROM information_schema.columns
    WHERE table_schema='public' AND table_name='credit_buckets'
      AND column_name='refund_held_amount' AND data_type='bigint' AND is_nullable='NO'
      AND column_default IS NOT NULL AND position('0' IN column_default) > 0;
    SELECT count(*) INTO constraint_count
    FROM pg_constraint
    WHERE conrelid IN ('public.top_up_purchases'::regclass, 'public.credit_buckets'::regclass)
      AND conname IN ('ck_top_up_purchases_status','ck_top_up_purchases_timestamps',
        'ck_credit_buckets_amounts_phase3c');
    IF purchase_column_count <> 3 OR held_column_count <> 1 OR constraint_count <> 3 THEN
        RAISE EXCEPTION 'Phase3C refund saga schema validation failed';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_indexes WHERE schemaname='public'
        AND tablename='top_up_purchases' AND indexname='idx_top_up_purchases_refund_reconciliation'
        AND position('REFUND_PENDING' IN indexdef) > 0 AND position('REVIEW_REQUIRED' IN indexdef) > 0) THEN
        RAISE EXCEPTION 'Phase3C refund reconciliation partial index validation failed';
    END IF;
END
$$;
COMMIT;
