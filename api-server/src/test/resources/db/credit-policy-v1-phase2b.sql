-- Credit Policy v1 수동 PostgreSQL DDL.
-- 애플리케이션 배포 전에 psql ON_ERROR_STOP=1로 적용하고, 적용 후 Hibernate는 validate로 실행한다.

SELECT table_name, column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'public'
  AND ((table_name = 'users' AND column_name = 'id')
    OR (table_name = 'user_credits' AND column_name IN ('user_id', 'balance', 'version'))
    OR (table_name = 'credit_history' AND column_name IN ('id', 'user_id')))
ORDER BY table_name, column_name;

BEGIN;

SET LOCAL lock_timeout = '5s';

DO $$
DECLARE
    users_id_type text;
    users_primary_key_count integer;
    required_legacy_column_count integer;
    orphan_wallet_count bigint;
BEGIN
    SELECT data_type
    INTO users_id_type
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND table_name = 'users'
      AND column_name = 'id';

    IF users_id_type IS DISTINCT FROM 'uuid' THEN
        RAISE EXCEPTION 'Expected public.users.id uuid, found %', users_id_type;
    END IF;

    SELECT count(*)
    INTO users_primary_key_count
    FROM pg_constraint constraint_info
    JOIN pg_class table_info ON table_info.oid = constraint_info.conrelid
    JOIN pg_namespace schema_info ON schema_info.oid = table_info.relnamespace
    WHERE schema_info.nspname = 'public'
      AND table_info.relname = 'users'
      AND constraint_info.contype = 'p'
      AND pg_get_constraintdef(constraint_info.oid) = 'PRIMARY KEY (id)';

    IF users_primary_key_count <> 1 THEN
        RAISE EXCEPTION 'Expected public.users primary key on id';
    END IF;

    SELECT count(*)
    INTO required_legacy_column_count
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND ((table_name = 'user_credits' AND column_name IN ('user_id', 'balance', 'version', 'created_at', 'updated_at'))
        OR (table_name = 'credit_history' AND column_name IN ('id', 'user_id', 'amount', 'balance_snapshot', 'type', 'status', 'created_at')));

    IF required_legacy_column_count <> 12 THEN
        RAISE EXCEPTION 'Expected 12 legacy wallet/history columns, found %', required_legacy_column_count;
    END IF;

    SELECT count(*)
    INTO orphan_wallet_count
    FROM public.user_credits wallet
    LEFT JOIN public.users app_user ON app_user.id = wallet.user_id
    WHERE app_user.id IS NULL;

    IF orphan_wallet_count <> 0 THEN
        RAISE EXCEPTION 'Found % orphan user_credits rows; resolve before DDL', orphan_wallet_count;
    END IF;
END
$$;

UPDATE public.user_credits
SET version = 0
WHERE version IS NULL;

ALTER TABLE public.user_credits
    ALTER COLUMN version SET DEFAULT 0,
    ALTER COLUMN version SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_user_credits_balance_nonnegative'
    ) THEN
        ALTER TABLE public.user_credits
            ADD CONSTRAINT ck_user_credits_balance_nonnegative CHECK (balance >= 0);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_user_credits_user_id'
    ) THEN
        ALTER TABLE public.user_credits
            ADD CONSTRAINT fk_user_credits_user_id
            FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;
    END IF;
END
$$;

CREATE TABLE IF NOT EXISTS public.credit_buckets (
    bucket_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    bucket_type varchar(30) NOT NULL,
    grant_key varchar(180) NOT NULL,
    granted_amount bigint NOT NULL,
    available_amount bigint NOT NULL,
    reserved_amount bigint NOT NULL DEFAULT 0,
    granted_at timestamp without time zone NOT NULL,
    expires_at timestamp without time zone,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT uk_credit_buckets_grant_key UNIQUE (grant_key),
    CONSTRAINT fk_credit_buckets_user_id
        FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE,
    CONSTRAINT ck_credit_buckets_type
        CHECK (bucket_type IN ('BETA', 'PRO_PLAN', 'TOP_UP')),
    CONSTRAINT ck_credit_buckets_amounts
        CHECK (granted_amount > 0 AND available_amount >= 0 AND reserved_amount >= 0
            AND available_amount + reserved_amount <= granted_amount)
);

CREATE INDEX IF NOT EXISTS idx_credit_buckets_fifo
    ON public.credit_buckets (user_id, bucket_type, expires_at, granted_at)
    WHERE available_amount > 0;
CREATE INDEX IF NOT EXISTS idx_credit_buckets_expiry
    ON public.credit_buckets (expires_at) WHERE expires_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.credit_events (
    event_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_type varchar(30) NOT NULL,
    status varchar(30) NOT NULL,
    requested_amount bigint NOT NULL,
    committed_amount bigint NOT NULL DEFAULT 0,
    released_amount bigint NOT NULL DEFAULT 0,
    balance_snapshot bigint NOT NULL,
    idempotency_key varchar(180) NOT NULL,
    reference_id uuid,
    description varchar(255) NOT NULL,
    settlement_reason varchar(30),
    stale_after_at timestamp without time zone,
    settled_at timestamp without time zone,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT uk_credit_events_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT fk_credit_events_user_id
        FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE,
    CONSTRAINT ck_credit_events_type
        CHECK (event_type IN ('GRANT', 'RESERVATION', 'USE', 'SYSTEM_REFUND', 'PURCHASE_REFUND', 'EXPIRY', 'ADMIN_ADJUSTMENT')),
    CONSTRAINT ck_credit_events_status CHECK (status IN ('RESERVED', 'PARTIALLY_SETTLED', 'SETTLED')),
    CONSTRAINT ck_credit_events_amount
        CHECK (requested_amount > 0 AND committed_amount >= 0 AND released_amount >= 0
            AND committed_amount + released_amount <= requested_amount
            AND balance_snapshot >= 0
            AND (status <> 'SETTLED' OR committed_amount + released_amount = requested_amount))
);

CREATE INDEX IF NOT EXISTS idx_credit_events_user_created
    ON public.credit_events (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_credit_events_reference ON public.credit_events (reference_id, event_type);
CREATE INDEX IF NOT EXISTS idx_credit_events_stale ON public.credit_events (status, stale_after_at);

CREATE TABLE IF NOT EXISTS public.credit_allocations (
    allocation_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    credit_event_id uuid NOT NULL,
    credit_bucket_id uuid NOT NULL,
    allocated_amount bigint NOT NULL,
    committed_amount bigint NOT NULL DEFAULT 0,
    released_amount bigint NOT NULL DEFAULT 0,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT uk_credit_allocations_event_bucket UNIQUE (credit_event_id, credit_bucket_id),
    CONSTRAINT fk_credit_allocations_user_id
        FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE,
    CONSTRAINT fk_credit_allocations_event_id
        FOREIGN KEY (credit_event_id) REFERENCES public.credit_events(event_id),
    CONSTRAINT fk_credit_allocations_bucket_id
        FOREIGN KEY (credit_bucket_id) REFERENCES public.credit_buckets(bucket_id),
    CONSTRAINT ck_credit_allocations_amount CHECK (allocated_amount > 0 AND committed_amount >= 0
        AND released_amount >= 0 AND committed_amount + released_amount <= allocated_amount)
);

CREATE INDEX IF NOT EXISTS idx_credit_allocations_user_created
    ON public.credit_allocations (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_credit_allocations_bucket
    ON public.credit_allocations (credit_bucket_id);

DO $$
DECLARE
    required_credit_column_count integer;
    required_constraint_count integer;
BEGIN
    SELECT count(*)
    INTO required_credit_column_count
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND ((table_name = 'credit_buckets' AND column_name IN (
              'bucket_id', 'user_id', 'bucket_type', 'grant_key', 'granted_amount',
              'available_amount', 'reserved_amount', 'granted_at', 'expires_at', 'version', 'created_at', 'updated_at'))
        OR (table_name = 'credit_events' AND column_name IN (
              'event_id', 'user_id', 'event_type', 'status', 'requested_amount', 'committed_amount',
              'released_amount', 'balance_snapshot', 'idempotency_key', 'reference_id', 'description',
              'settlement_reason', 'stale_after_at', 'settled_at', 'version', 'created_at', 'updated_at'))
        OR (table_name = 'credit_allocations' AND column_name IN (
              'allocation_id', 'user_id', 'credit_event_id', 'credit_bucket_id', 'allocated_amount',
              'committed_amount', 'released_amount', 'version', 'created_at', 'updated_at')));

    IF required_credit_column_count <> 39 THEN
        RAISE EXCEPTION 'Expected 39 credit policy columns, found %', required_credit_column_count;
    END IF;

    SELECT count(*)
    INTO required_constraint_count
    FROM pg_constraint
    WHERE conname IN (
        'ck_user_credits_balance_nonnegative',
        'fk_user_credits_user_id',
        'uk_credit_buckets_grant_key',
        'fk_credit_buckets_user_id',
        'ck_credit_buckets_type',
        'ck_credit_buckets_amounts',
        'uk_credit_events_idempotency_key',
        'fk_credit_events_user_id',
        'ck_credit_events_type',
        'ck_credit_events_status',
        'ck_credit_events_amount',
        'uk_credit_allocations_event_bucket',
        'fk_credit_allocations_user_id',
        'fk_credit_allocations_event_id',
        'fk_credit_allocations_bucket_id',
        'ck_credit_allocations_amount');

    IF required_constraint_count <> 16 THEN
        RAISE EXCEPTION 'Expected 16 named credit policy constraints, found %', required_constraint_count;
    END IF;
END
$$;

SELECT table_name, column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('credit_buckets', 'credit_events', 'credit_allocations')
ORDER BY table_name, ordinal_position;

COMMIT;
