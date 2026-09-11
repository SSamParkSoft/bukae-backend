-- Additive Service Pass product-code compatibility migration.
-- Apply after the existing Toss billing sandbox migration. This migration
-- preserves legacy rows and keeps the settled-entitlement check NOT VALID.
BEGIN;

SET LOCAL lock_timeout = '5s';

DO $$
BEGIN
    IF to_regclass('public.payment_transactions') IS NULL
       OR to_regclass('public.billing_checkout_sessions') IS NULL
       OR to_regclass('public.top_up_purchases') IS NULL THEN
        RAISE EXCEPTION 'Toss billing tables must exist before service-pass migration';
    END IF;

    ALTER TABLE public.top_up_purchases
        ALTER COLUMN qualifying_subscription_id DROP NOT NULL;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.top_up_purchases'::regclass
          AND conname = 'fk_top_up_purchases_subscription') THEN
        ALTER TABLE public.top_up_purchases
            ADD CONSTRAINT fk_top_up_purchases_subscription
            FOREIGN KEY (qualifying_subscription_id)
            REFERENCES public.subscriptions(subscription_id)
            NOT VALID;
    END IF;

    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code'
          AND position('SERVICE_PASS_7000' in pg_get_constraintdef(oid)) = 0) THEN
        ALTER TABLE public.payment_transactions
            DROP CONSTRAINT ck_payment_transactions_product_code;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code') THEN
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT ck_payment_transactions_product_code
            CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH', 'TOP_UP_7000', 'SERVICE_PASS_7000'));
    END IF;

    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_checkout_sessions'::regclass
          AND conname = 'ck_billing_checkout_sessions_product_code'
          AND position('SERVICE_PASS_7000' in pg_get_constraintdef(oid)) = 0) THEN
        ALTER TABLE public.billing_checkout_sessions
            DROP CONSTRAINT ck_billing_checkout_sessions_product_code;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.billing_checkout_sessions'::regclass
          AND conname = 'ck_billing_checkout_sessions_product_code') THEN
        ALTER TABLE public.billing_checkout_sessions
            ADD CONSTRAINT ck_billing_checkout_sessions_product_code
            CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH', 'TOP_UP_7000', 'SERVICE_PASS_7000'));
    END IF;

    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_settled_entitlement'
          AND position('SERVICE_PASS_7000' in pg_get_constraintdef(oid)) = 0) THEN
        ALTER TABLE public.payment_transactions
            DROP CONSTRAINT ck_payment_transactions_settled_entitlement;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_settled_entitlement') THEN
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT ck_payment_transactions_settled_entitlement
            CHECK (
                status NOT IN ('PAID', 'REFUND_PENDING', 'REFUNDED')
                OR (
                    (product_code IN ('TOP_UP_7000', 'SERVICE_PASS_7000')
                        AND subscription_id IS NULL AND top_up_purchase_id IS NOT NULL)
                    OR (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
                        AND subscription_id IS NOT NULL AND top_up_purchase_id IS NULL)
                )
            ) NOT VALID;
    END IF;
END $$;

COMMIT;
