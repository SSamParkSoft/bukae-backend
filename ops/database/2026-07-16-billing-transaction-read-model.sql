-- Additive read-model fields for authenticated billing history.
-- Apply after 2026-07-15-billing-payment-transactions.sql.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.payment_transactions
    ADD COLUMN IF NOT EXISTS payment_origin varchar(30),
    ADD COLUMN IF NOT EXISTS currency varchar(3),
    ADD COLUMN IF NOT EXISTS receipt_url varchar(2048),
    ADD COLUMN IF NOT EXISTS status_changed_at timestamp(6);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.payment_transactions
               WHERE payment_origin IS NULL
                 AND payment_reference IS NOT NULL
                 AND payment_reference NOT LIKE 'manual:%') THEN
        RAISE EXCEPTION 'unexpected pre-PG payment reference; classify origin manually';
    END IF;
END $$;

UPDATE public.payment_transactions
SET payment_origin = COALESCE(payment_origin, 'MANUAL_TEST'),
    currency = COALESCE(currency, 'KRW'),
    status_changed_at = COALESCE(status_changed_at, paid_at, updated_at, created_at)
WHERE payment_origin IS NULL OR currency IS NULL OR status_changed_at IS NULL;

ALTER TABLE public.payment_transactions
    ALTER COLUMN payment_origin SET NOT NULL,
    ALTER COLUMN currency SET NOT NULL,
    ALTER COLUMN status_changed_at SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'public.payment_transactions'::regclass
                     AND conname = 'ck_payment_transactions_origin') THEN
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT ck_payment_transactions_origin
            CHECK (payment_origin IN ('MANUAL_TEST', 'PG'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'public.payment_transactions'::regclass
                     AND conname = 'ck_payment_transactions_currency') THEN
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT ck_payment_transactions_currency
            CHECK (currency = 'KRW');
    END IF;
END $$;

DO $$
BEGIN
    IF (SELECT count(*) FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname IN ('ck_payment_transactions_origin', 'ck_payment_transactions_currency')) <> 2 THEN
        RAISE EXCEPTION 'payment transaction read model constraints are incomplete';
    END IF;
END $$;

DO $$
BEGIN
    IF (SELECT count(*) FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'payment_transactions'
          AND column_name IN (
              'payment_origin', 'currency', 'receipt_url', 'status_changed_at')) <> 4 THEN
        RAISE EXCEPTION 'payment transaction read model columns are incomplete';
    END IF;
END $$;

COMMIT;
