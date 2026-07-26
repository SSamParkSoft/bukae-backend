-- Phase 3C follow-up: preserve historical 10,000 KRW top-ups and allow new 9,900 KRW top-ups.
-- Apply after a read-only preflight and before deploying the matching backend @Check/catalog.
BEGIN;
SET LOCAL lock_timeout = '5s';

SELECT COUNT(*) AS invalid_top_up_snapshots_before_ddl
FROM public.top_up_purchases
WHERE policy_version <> 'v1'
   OR credit_amount <> 7000
   OR price_krw NOT IN (9900, 10000);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM public.top_up_purchases
        WHERE policy_version <> 'v1'
           OR credit_amount <> 7000
           OR price_krw NOT IN (9900, 10000)
    ) THEN
        RAISE EXCEPTION 'invalid top-up snapshot rows block dual-price constraint migration';
    END IF;
END
$$;

ALTER TABLE public.top_up_purchases
    DROP CONSTRAINT IF EXISTS ck_top_up_purchases_snapshot;

ALTER TABLE public.top_up_purchases
    ADD CONSTRAINT ck_top_up_purchases_snapshot
    CHECK (
        policy_version = 'v1'
        AND credit_amount = 7000
        AND price_krw IN (9900, 10000)
    );

SELECT COUNT(*) AS invalid_top_up_snapshots_after_ddl
FROM public.top_up_purchases
WHERE policy_version <> 'v1'
   OR credit_amount <> 7000
   OR price_krw NOT IN (9900, 10000);

COMMIT;
