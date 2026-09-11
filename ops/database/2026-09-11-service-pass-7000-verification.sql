-- Read-only verification for the additive Service Pass product-code migration.
BEGIN;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'top_up_purchases'
          AND column_name = 'qualifying_subscription_id'
          AND is_nullable = 'YES') THEN
        RAISE EXCEPTION 'top_up_purchases qualifying subscription must be nullable for service pass';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.top_up_purchases'::regclass
          AND conname = 'fk_top_up_purchases_subscription'
          AND contype = 'f'
          AND position('FOREIGN KEY (qualifying_subscription_id)' IN pg_get_constraintdef(oid)) > 0
          AND position('subscriptions(subscription_id)' IN pg_get_constraintdef(oid)) > 0) THEN
        RAISE EXCEPTION 'top_up_purchases subscription foreign key must be preserved';
    END IF;
    IF COALESCE(position('SERVICE_PASS_7000' in (
        SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code')), 0) = 0
       OR COALESCE(position('SERVICE_PASS_7000' in (
        SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conrelid = 'public.billing_checkout_sessions'::regclass
          AND conname = 'ck_billing_checkout_sessions_product_code')), 0) = 0
       OR COALESCE(position('SERVICE_PASS_7000' in (
        SELECT pg_get_constraintdef(oid) FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_settled_entitlement')), 0) = 0 THEN
        RAISE EXCEPTION 'service pass product code constraints are incomplete';
    END IF;
END $$;

SELECT 'service_pass_7000' AS section, 'PASS' AS result;
COMMIT;
