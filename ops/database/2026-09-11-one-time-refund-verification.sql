-- Read-only verification for the additive one-time refund provider state.
BEGIN;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'top_up_purchases'
          AND column_name = 'refund_provider_status'
          AND data_type = 'character varying'
          AND character_maximum_length = 30) THEN
        RAISE EXCEPTION 'top_up_purchases refund provider status column is missing or has the wrong shape';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.top_up_purchases'::regclass
          AND conname = 'ck_top_up_purchases_refund_provider_status'
          AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%PREPARED%'
          AND pg_get_constraintdef(oid) LIKE '%CALL_STARTED%'
          AND pg_get_constraintdef(oid) LIKE '%SUCCEEDED%'
          AND pg_get_constraintdef(oid) LIKE '%FAILED%'
          AND pg_get_constraintdef(oid) LIKE '%UNKNOWN%') THEN
        RAISE EXCEPTION 'top_up_purchases refund provider status check is missing or incomplete';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM pg_indexes
        WHERE schemaname = 'public'
          AND tablename = 'top_up_purchases'
          AND indexname = 'idx_top_up_purchases_refund_provider') THEN
        RAISE EXCEPTION 'top_up_purchases refund provider index is missing';
    END IF;
END $$;

SELECT 'one_time_refund' AS section, 'PASS' AS result;
COMMIT;
