-- Toss Payments sandbox billing lifecycle (additive, idempotent).
-- Apply after the existing credit, top-up, payment, and billing read-model SQL.
-- This file is only executed in isolated verification tests in this task.
-- The settled-entitlement check is NOT VALID on first rollout so legacy orphan
-- rows remain readable; it still rejects new invalid rows. Operators validate it
-- separately after cleaning and reviewing those legacy rows.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.payment_transactions
    ADD COLUMN IF NOT EXISTS provider_order_id varchar(64),
    ADD COLUMN IF NOT EXISTS top_up_purchase_id uuid;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'uk_payment_transactions_provider_order_id') THEN
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT uk_payment_transactions_provider_order_id
            UNIQUE (provider_order_id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'fk_payment_transactions_top_up_purchase') THEN
        IF to_regclass('public.top_up_purchases') IS NULL THEN
            RAISE EXCEPTION 'top_up_purchases must exist before Toss payment migration';
        END IF;
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT fk_payment_transactions_top_up_purchase
            FOREIGN KEY (top_up_purchase_id)
            REFERENCES public.top_up_purchases(purchase_id)
            ON DELETE RESTRICT;
    END IF;

    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code'
          AND position('TOP_UP_7000' in pg_get_constraintdef(oid)) = 0) THEN
        ALTER TABLE public.payment_transactions
            DROP CONSTRAINT ck_payment_transactions_product_code;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.payment_transactions'::regclass
          AND conname = 'ck_payment_transactions_product_code') THEN
        ALTER TABLE public.payment_transactions
            ADD CONSTRAINT ck_payment_transactions_product_code
            CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH', 'TOP_UP_7000'));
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
                    (product_code = 'TOP_UP_7000'
                        AND subscription_id IS NULL AND top_up_purchase_id IS NOT NULL)
                    OR (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
                        AND subscription_id IS NOT NULL AND top_up_purchase_id IS NULL)
                )
            ) NOT VALID;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.billing_checkout_sessions (
    checkout_session_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    product_code varchar(30) NOT NULL,
    flow varchar(30) NOT NULL,
    provider varchar(30) NOT NULL,
    customer_key varchar(64) NOT NULL,
    provider_order_id varchar(64),
    amount_krw bigint NOT NULL,
    currency varchar(3) NOT NULL,
    idempotency_key varchar(200) NOT NULL,
    status varchar(30) NOT NULL,
    expires_at timestamp(6) NOT NULL,
    failure_code varchar(100),
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp(6) NOT NULL,
    updated_at timestamp(6) NOT NULL,
    CONSTRAINT uk_billing_checkout_sessions_user_idempotency
        UNIQUE (user_id, idempotency_key),
    CONSTRAINT uk_billing_checkout_sessions_provider_order_id
        UNIQUE (provider_order_id),
    CONSTRAINT ck_billing_checkout_sessions_product_code
        CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH', 'TOP_UP_7000')),
    CONSTRAINT ck_billing_checkout_sessions_provider
        CHECK (provider = 'TOSS'),
    CONSTRAINT ck_billing_checkout_sessions_flow
        CHECK (flow IN ('BILLING_AUTH', 'ONE_TIME_PAYMENT')),
    CONSTRAINT ck_billing_checkout_sessions_status
        CHECK (status IN ('CREATED', 'AUTHENTICATED', 'CONFIRMING', 'PAID',
                          'FAILED', 'REVIEW_REQUIRED', 'EXPIRED')),
    CONSTRAINT ck_billing_checkout_sessions_amount
        CHECK (amount_krw > 0),
    CONSTRAINT ck_billing_checkout_sessions_currency
        CHECK (currency = 'KRW'),
    CONSTRAINT fk_billing_checkout_sessions_user
        FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT
);

CREATE TABLE IF NOT EXISTS public.billing_payment_methods (
    payment_method_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    checkout_session_id uuid,
    provider varchar(30) NOT NULL,
    customer_key varchar(64) NOT NULL,
    billing_key_ciphertext text NOT NULL,
    encryption_key_version integer NOT NULL,
    status varchar(30) NOT NULL,
    card_company varchar(80),
    card_number_masked varchar(40),
    active boolean NOT NULL DEFAULT true,
    registered_at timestamp(6) NOT NULL,
    deleted_at timestamp(6),
    created_at timestamp(6) NOT NULL,
    updated_at timestamp(6) NOT NULL,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT ck_billing_payment_methods_key_version
        CHECK (encryption_key_version > 0),
    CONSTRAINT ck_billing_payment_methods_provider
        CHECK (provider = 'TOSS'),
    CONSTRAINT ck_billing_payment_methods_status
        CHECK (status IN ('ACTIVE', 'DISABLED', 'DELETED')),
    CONSTRAINT ck_billing_payment_methods_lifecycle
        CHECK (
            (status = 'ACTIVE' AND active AND deleted_at IS NULL)
            OR (status = 'DISABLED' AND NOT active AND deleted_at IS NULL)
            OR (status = 'DELETED' AND NOT active AND deleted_at IS NOT NULL)
        ),
    CONSTRAINT fk_billing_payment_methods_user
        FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_billing_payment_methods_checkout_session
        FOREIGN KEY (checkout_session_id)
        REFERENCES public.billing_checkout_sessions(checkout_session_id) ON DELETE RESTRICT
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_billing_payment_methods_active_user_provider
    ON public.billing_payment_methods (user_id, provider)
    WHERE active;

CREATE UNIQUE INDEX IF NOT EXISTS ux_billing_payment_methods_checkout_session
    ON public.billing_payment_methods (checkout_session_id)
    WHERE checkout_session_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.billing_renewal_attempts (
    renewal_attempt_id uuid PRIMARY KEY,
    source_subscription_id uuid NOT NULL,
    payment_method_id uuid NOT NULL,
    logical_renewal_key varchar(200) NOT NULL,
    attempt_number integer NOT NULL,
    provider_order_id varchar(64) NOT NULL,
    original_due_at timestamp(6) NOT NULL,
    retry_at timestamp(6),
    status varchar(30) NOT NULL,
    failure_category varchar(30),
    failure_code varchar(100),
    payment_transaction_id uuid,
    created_at timestamp(6) NOT NULL,
    updated_at timestamp(6) NOT NULL,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT uk_billing_renewal_attempts_provider_order_id
        UNIQUE (provider_order_id),
    CONSTRAINT uk_billing_renewal_attempts_logical_attempt
        UNIQUE (logical_renewal_key, attempt_number),
    CONSTRAINT ck_billing_renewal_attempts_attempt_number
        CHECK (attempt_number IN (0, 1)),
    CONSTRAINT ck_billing_renewal_attempts_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCEEDED', 'FAILED', 'REVIEW_REQUIRED')),
    CONSTRAINT fk_billing_renewal_attempts_subscription
        FOREIGN KEY (source_subscription_id)
        REFERENCES public.subscriptions(subscription_id) ON DELETE RESTRICT,
    CONSTRAINT fk_billing_renewal_attempts_payment_method
        FOREIGN KEY (payment_method_id)
        REFERENCES public.billing_payment_methods(payment_method_id) ON DELETE RESTRICT,
    CONSTRAINT fk_billing_renewal_attempts_payment_transaction
        FOREIGN KEY (payment_transaction_id)
        REFERENCES public.payment_transactions(payment_transaction_id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_billing_renewal_attempts_due_status
    ON public.billing_renewal_attempts (status, original_due_at, retry_at);

CREATE TABLE IF NOT EXISTS public.billing_webhook_events (
    billing_webhook_event_id uuid PRIMARY KEY,
    provider varchar(30) NOT NULL,
    deduplication_key varchar(200) NOT NULL,
    event_type varchar(100) NOT NULL,
    provider_payment_key varchar(200),
    provider_order_id varchar(64),
    provider_status varchar(50),
    payload jsonb NOT NULL,
    received_at timestamp(6) NOT NULL,
    processed_at timestamp(6),
    processing_status varchar(30) NOT NULL,
    failure_reason varchar(255),
    created_at timestamp(6) NOT NULL,
    updated_at timestamp(6) NOT NULL,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT uk_billing_webhook_events_deduplication_key
        UNIQUE (deduplication_key),
    CONSTRAINT ck_billing_webhook_events_provider
        CHECK (provider = 'TOSS'),
    CONSTRAINT ck_billing_webhook_events_processing_status
        CHECK (processing_status IN ('RECEIVED', 'PROCESSING', 'PROCESSED', 'FAILED', 'REVIEW_REQUIRED'))
);

CREATE INDEX IF NOT EXISTS idx_billing_webhook_events_order_status
    ON public.billing_webhook_events (provider_order_id, provider_status);

COMMIT;
