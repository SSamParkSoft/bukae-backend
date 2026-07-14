-- Phase 3A: Pro subscription authority and monthly service periods only.
-- No payment, credit grant, scheduler, cancellation calculation, or top-up behavior is introduced here.
BEGIN;
SET LOCAL lock_timeout = '5s';

CREATE TABLE IF NOT EXISTS public.subscriptions (
    subscription_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    product_code varchar(30) NOT NULL,
    status varchar(30) NOT NULL,
    service_start_at timestamp without time zone NOT NULL,
    service_end_at timestamp without time zone NOT NULL,
    total_price_krw bigint NOT NULL,
    monthly_credits bigint NOT NULL,
    term_months integer NOT NULL,
    period_count integer NOT NULL,
    refund_per_period_krw bigint NOT NULL,
    policy_version varchar(30) NOT NULL,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT fk_subscriptions_user_id FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE,
    CONSTRAINT ck_subscriptions_product CHECK (product_code IN ('PRO_MONTHLY','PRO_SIX_MONTH')),
    CONSTRAINT ck_subscriptions_status CHECK (status IN ('ACTIVE','CANCEL_SCHEDULED','ENDED','REFUNDED')),
    CONSTRAINT ck_subscriptions_amounts CHECK (
        total_price_krw > 0 AND monthly_credits > 0 AND term_months > 0 AND period_count > 0
        AND refund_per_period_krw >= 0 AND service_end_at > service_start_at)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_subscriptions_user_active
    ON public.subscriptions (user_id)
    WHERE status IN ('ACTIVE','CANCEL_SCHEDULED');
CREATE INDEX IF NOT EXISTS idx_subscriptions_user_created
    ON public.subscriptions (user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_subscriptions_status_end
    ON public.subscriptions (status, service_end_at);

CREATE TABLE IF NOT EXISTS public.subscription_periods (
    subscription_period_id uuid PRIMARY KEY,
    subscription_id uuid NOT NULL,
    user_id uuid NOT NULL,
    period_index integer NOT NULL,
    period_start_at timestamp without time zone NOT NULL,
    period_end_at timestamp without time zone NOT NULL,
    status varchar(30) NOT NULL,
    credit_amount bigint NOT NULL,
    refund_amount_krw bigint NOT NULL,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT uk_subscription_periods_index UNIQUE (subscription_id, period_index),
    CONSTRAINT fk_subscription_periods_subscription_id
        FOREIGN KEY (subscription_id) REFERENCES public.subscriptions(subscription_id) ON DELETE CASCADE,
    CONSTRAINT fk_subscription_periods_user_id FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE,
    CONSTRAINT ck_subscription_periods_status CHECK (status IN ('SCHEDULED','GRANTED','USED','REFUNDED')),
    CONSTRAINT ck_subscription_periods_values CHECK (
        period_index > 0 AND credit_amount > 0 AND refund_amount_krw >= 0 AND period_end_at > period_start_at)
);

CREATE INDEX IF NOT EXISTS idx_subscription_periods_user_start
    ON public.subscription_periods (user_id, period_start_at);
CREATE INDEX IF NOT EXISTS idx_subscription_periods_status_start
    ON public.subscription_periods (status, period_start_at);

DO $$
DECLARE column_count integer;
BEGIN
    SELECT count(*) INTO column_count
    FROM information_schema.columns
    WHERE table_schema='public' AND (
      (table_name='subscriptions' AND column_name IN (
        'subscription_id','user_id','product_code','status','service_start_at','service_end_at',
        'total_price_krw','monthly_credits','term_months','period_count','refund_per_period_krw',
        'policy_version','version','created_at','updated_at')) OR
      (table_name='subscription_periods' AND column_name IN (
        'subscription_period_id','subscription_id','user_id','period_index','period_start_at','period_end_at',
        'status','credit_amount','refund_amount_krw','version','created_at','updated_at')));
    IF column_count <> 27 THEN
        RAISE EXCEPTION 'Phase3A subscription schema validation failed: expected 27 columns, found %', column_count;
    END IF;
END
$$;
COMMIT;
