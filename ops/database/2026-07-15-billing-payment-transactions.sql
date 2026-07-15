-- PG 연동 전 수동 결제와 이후 실제 PG 결제의 공통 멱등 기록.
-- 실제 운영 적용 전 대상 DB, 백업, ddl-auto=validate를 확인한다.
BEGIN;

SET LOCAL lock_timeout = '5s';

CREATE TABLE IF NOT EXISTS public.payment_transactions (
    payment_transaction_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    product_code varchar(30) NOT NULL,
    status varchar(30) NOT NULL,
    amount_krw bigint NOT NULL,
    idempotency_key varchar(200) NOT NULL,
    payment_reference varchar(200),
    subscription_id uuid,
    paid_at timestamp(6),
    review_reason varchar(255),
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp(6) NOT NULL,
    updated_at timestamp(6) NOT NULL,
    CONSTRAINT uk_payment_transactions_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT uk_payment_transactions_payment_reference UNIQUE (payment_reference),
    CONSTRAINT ck_payment_transactions_product_code CHECK (product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')),
    CONSTRAINT ck_payment_transactions_status CHECK (
        status IN ('CREATED', 'PAID', 'FAILED', 'REFUND_PENDING', 'REFUNDED', 'REVIEW_REQUIRED')),
    CONSTRAINT ck_payment_transactions_amount CHECK (amount_krw > 0),
    CONSTRAINT fk_payment_transactions_user FOREIGN KEY (user_id)
        REFERENCES public.users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_payment_transactions_subscription FOREIGN KEY (subscription_id)
        REFERENCES public.subscriptions(subscription_id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_payment_transactions_user_created
    ON public.payment_transactions (user_id, created_at DESC, payment_transaction_id DESC);

DO $$
BEGIN
    IF (SELECT count(*) FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'payment_transactions'
          AND column_name IN (
              'payment_transaction_id', 'user_id', 'product_code', 'status', 'amount_krw',
              'idempotency_key', 'payment_reference', 'subscription_id', 'paid_at',
              'review_reason', 'version', 'created_at', 'updated_at')) <> 13 THEN
        RAISE EXCEPTION 'payment_transactions columns are incomplete';
    END IF;
END $$;

COMMIT;
