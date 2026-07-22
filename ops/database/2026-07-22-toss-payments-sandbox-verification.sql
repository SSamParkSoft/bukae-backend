-- Read-only fail-fast verification for the Toss Payments sandbox lifecycle schema.
BEGIN;

DO $$
DECLARE
    required_tables text[] := ARRAY[
        'billing_checkout_sessions',
        'billing_payment_methods',
        'billing_renewal_attempts',
        'billing_webhook_events'
    ];
    table_name text;
BEGIN
    FOREACH table_name IN ARRAY required_tables LOOP
        IF to_regclass('public.' || table_name) IS NULL THEN
            RAISE EXCEPTION 'missing Toss billing table: %', table_name;
        END IF;
    END LOOP;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_checkout_sessions'
          AND column_name = 'checkout_session_id' AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_checkout_sessions'
          AND column_name = 'user_id' AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_checkout_sessions'
          AND column_name = 'idempotency_key' AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_checkout_sessions'
          AND column_name = 'provider_order_id')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_checkout_sessions'
          AND column_name = 'expires_at' AND is_nullable = 'NO') THEN
        RAISE EXCEPTION 'billing_checkout_sessions required shape is incomplete';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_payment_methods'
          AND column_name = 'billing_key_ciphertext' AND data_type = 'text'
          AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_payment_methods'
          AND column_name = 'encryption_key_version' AND data_type = 'integer'
          AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_payment_methods'
          AND column_name = 'active' AND data_type = 'boolean'
          AND is_nullable = 'NO') THEN
        RAISE EXCEPTION 'billing_payment_methods required shape is incomplete';
    END IF;

    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_payment_methods'
          AND column_name IN ('card_number', 'pan', 'billing_key')) THEN
        RAISE EXCEPTION 'billing_payment_methods contains a raw payment secret/card column';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_renewal_attempts'
          AND column_name = 'source_subscription_id' AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_renewal_attempts'
          AND column_name = 'attempt_number' AND data_type = 'integer'
          AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_renewal_attempts'
          AND column_name = 'retry_at')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_renewal_attempts'
          AND column_name = 'provider_order_id' AND is_nullable = 'NO') THEN
        RAISE EXCEPTION 'billing_renewal_attempts required shape is incomplete';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_webhook_events'
          AND column_name = 'payload' AND data_type = 'jsonb' AND is_nullable = 'NO')
       OR NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'billing_webhook_events'
          AND column_name = 'deduplication_key' AND is_nullable = 'NO') THEN
        RAISE EXCEPTION 'billing_webhook_events required shape is incomplete';
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_checkout_sessions'::regclass
          AND conname = 'uk_billing_checkout_sessions_user_idempotency')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_checkout_sessions'::regclass
          AND conname = 'uk_billing_checkout_sessions_provider_order_id')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_payment_methods'::regclass
          AND conname = 'ck_billing_payment_methods_key_version')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_payment_methods'::regclass
          AND conname = 'ck_billing_payment_methods_provider')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_payment_methods'::regclass
          AND conname = 'ck_billing_payment_methods_status')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_payment_methods'::regclass
          AND conname = 'ck_billing_payment_methods_lifecycle')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_renewal_attempts'::regclass
          AND conname = 'uk_billing_renewal_attempts_logical_attempt')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_renewal_attempts'::regclass
          AND conname = 'uk_billing_renewal_attempts_provider_order_id')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_webhook_events'::regclass
          AND conname = 'uk_billing_webhook_events_deduplication_key')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_checkout_sessions'::regclass
          AND conname = 'ck_billing_checkout_sessions_provider')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_webhook_events'::regclass
          AND conname = 'ck_billing_webhook_events_provider') THEN
        RAISE EXCEPTION 'Toss billing uniqueness/secret constraints are incomplete';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'uk_payment_transactions_provider_order_id')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code')
       OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_settled_entitlement') THEN
        RAISE EXCEPTION 'payment_transactions Toss extensions are incomplete';
    END IF;

    IF position('TOP_UP_7000' in (
        SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code')) = 0 THEN
        RAISE EXCEPTION 'payment_transactions product code constraint is not generalized';
    END IF;

    IF position('subscription_id' in (
        SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_settled_entitlement')) = 0
       OR position('top_up_purchase_id' in (
        SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_settled_entitlement')) = 0 THEN
        RAISE EXCEPTION 'settled entitlement XOR constraint is incomplete';
    END IF;
END $$;

SELECT 'toss_billing_schema' AS section, 'PASS' AS result;
COMMIT;
