-- Phase 3C: top-up purchase authority only. No controller or external PG approval/cancellation is introduced.
BEGIN;
SET LOCAL lock_timeout = '5s';

ALTER TABLE public.credit_history
    DROP CONSTRAINT IF EXISTS credit_history_type_check,
    DROP CONSTRAINT IF EXISTS ck_credit_history_type;
ALTER TABLE public.credit_history
    ADD CONSTRAINT ck_credit_history_type CHECK (
        type IN ('CHARGE','USE','EVENT','REFUND','PURCHASE_REFUND','ADMIN'));

CREATE TABLE IF NOT EXISTS public.top_up_purchases (
    purchase_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    qualifying_subscription_id uuid NOT NULL,
    status varchar(30) NOT NULL,
    policy_version varchar(30) NOT NULL,
    price_krw bigint NOT NULL,
    credit_amount bigint NOT NULL,
    idempotency_key varchar(180) NOT NULL,
    payment_reference varchar(180),
    paid_at timestamp without time zone,
    refunded_at timestamp without time zone,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT uk_top_up_purchases_idempotency UNIQUE (idempotency_key),
    CONSTRAINT fk_top_up_purchases_user_id
        FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE,
    CONSTRAINT fk_top_up_purchases_subscription
        FOREIGN KEY (qualifying_subscription_id) REFERENCES public.subscriptions(subscription_id),
    CONSTRAINT ck_top_up_purchases_status
        CHECK (status IN ('CREATED','PAID','REFUNDED','FAILED')),
    CONSTRAINT ck_top_up_purchases_snapshot
        CHECK (policy_version = 'v1' AND price_krw = 10000 AND credit_amount = 7000),
    CONSTRAINT ck_top_up_purchases_timestamps CHECK (
        (status IN ('CREATED','FAILED') AND paid_at IS NULL AND refunded_at IS NULL)
        OR (status = 'PAID' AND paid_at IS NOT NULL AND refunded_at IS NULL)
        OR (status = 'REFUNDED' AND paid_at IS NOT NULL AND refunded_at IS NOT NULL))
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_top_up_purchases_payment_reference
    ON public.top_up_purchases (payment_reference)
    WHERE payment_reference IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_top_up_purchases_user_created
    ON public.top_up_purchases (user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_top_up_purchases_subscription
    ON public.top_up_purchases (qualifying_subscription_id);
CREATE INDEX IF NOT EXISTS idx_top_up_purchases_created
    ON public.top_up_purchases (created_at, purchase_id)
    WHERE status = 'CREATED';

DO $$
DECLARE column_signature_count integer;
DECLARE constraint_count integer;
DECLARE index_count integer;
BEGIN
    SELECT count(*) INTO column_signature_count
    FROM information_schema.columns column_info
    JOIN (VALUES
        ('purchase_id','uuid','NO',NULL::bigint), ('user_id','uuid','NO',NULL),
        ('qualifying_subscription_id','uuid','NO',NULL), ('status','character varying','NO',30),
        ('policy_version','character varying','NO',30), ('price_krw','bigint','NO',NULL),
        ('credit_amount','bigint','NO',NULL), ('idempotency_key','character varying','NO',180),
        ('payment_reference','character varying','YES',180), ('paid_at','timestamp without time zone','YES',NULL),
        ('refunded_at','timestamp without time zone','YES',NULL), ('version','bigint','NO',NULL),
        ('created_at','timestamp without time zone','NO',NULL), ('updated_at','timestamp without time zone','NO',NULL))
        AS expected(column_name, data_type, is_nullable, max_length)
      ON expected.column_name = column_info.column_name
     AND expected.data_type = column_info.data_type
     AND expected.is_nullable = column_info.is_nullable
     AND expected.max_length IS NOT DISTINCT FROM column_info.character_maximum_length
    WHERE column_info.table_schema='public' AND column_info.table_name='top_up_purchases';
    IF column_signature_count <> 14 THEN
        RAISE EXCEPTION 'Phase3C top-up schema validation failed: expected 14 exact column signatures, found %', column_signature_count;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema='public' AND table_name='top_up_purchases'
                     AND column_name='version' AND column_default IS NOT NULL
                     AND position('0' IN column_default) > 0) THEN
        RAISE EXCEPTION 'Phase3C top-up schema validation failed: version default is missing';
    END IF;

    SELECT count(*) INTO constraint_count
    FROM pg_constraint constraint_info
    WHERE constraint_info.conrelid = 'public.top_up_purchases'::regclass
      AND ((constraint_info.conname='top_up_purchases_pkey'
              AND pg_get_constraintdef(constraint_info.oid)='PRIMARY KEY (purchase_id)')
        OR (constraint_info.conname='uk_top_up_purchases_idempotency'
              AND pg_get_constraintdef(constraint_info.oid)='UNIQUE (idempotency_key)')
        OR (constraint_info.conname='fk_top_up_purchases_user_id'
              AND position('FOREIGN KEY (user_id) REFERENCES users(id)' IN pg_get_constraintdef(constraint_info.oid)) > 0)
        OR (constraint_info.conname='fk_top_up_purchases_subscription'
              AND position('FOREIGN KEY (qualifying_subscription_id) REFERENCES subscriptions(subscription_id)' IN pg_get_constraintdef(constraint_info.oid)) > 0)
        OR (constraint_info.conname='ck_top_up_purchases_status'
              AND position('CREATED' IN pg_get_constraintdef(constraint_info.oid)) > 0
              AND position('REFUNDED' IN pg_get_constraintdef(constraint_info.oid)) > 0)
        OR (constraint_info.conname='ck_top_up_purchases_snapshot'
              AND position('10000' IN pg_get_constraintdef(constraint_info.oid)) > 0
              AND position('7000' IN pg_get_constraintdef(constraint_info.oid)) > 0)
        OR (constraint_info.conname='ck_top_up_purchases_timestamps'
              AND position('paid_at' IN pg_get_constraintdef(constraint_info.oid)) > 0
              AND position('refunded_at' IN pg_get_constraintdef(constraint_info.oid)) > 0));
    IF constraint_count <> 7 THEN
        RAISE EXCEPTION 'Phase3C top-up schema validation failed: expected 7 named constraints, found %', constraint_count;
    END IF;

    SELECT count(*) INTO index_count
    FROM pg_indexes
    WHERE schemaname='public' AND tablename='top_up_purchases'
      AND indexname IN ('uk_top_up_purchases_payment_reference','idx_top_up_purchases_user_created',
        'idx_top_up_purchases_subscription','idx_top_up_purchases_created');
    IF index_count <> 4
       OR position('UNIQUE' IN pg_get_indexdef('public.uk_top_up_purchases_payment_reference'::regclass)) = 0
       OR position('payment_reference IS NOT NULL' IN pg_get_indexdef('public.uk_top_up_purchases_payment_reference'::regclass)) = 0
       OR position('CREATED' IN pg_get_indexdef('public.idx_top_up_purchases_created'::regclass)) = 0 THEN
        RAISE EXCEPTION 'Phase3C top-up schema validation failed: required partial/index definitions are missing';
    END IF;
END
$$;
COMMIT;
