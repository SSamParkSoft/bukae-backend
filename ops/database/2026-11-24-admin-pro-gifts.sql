-- Apply before deploying the API and renewal workers. Enable gift issuance only
-- after every renewal worker honors gift_deferred_until, including on rollback.
BEGIN;
SET LOCAL lock_timeout = '3s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE public.pro_gift_grants (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id),
    granted_by uuid NOT NULL REFERENCES public.users(id),
    starts_at timestamp NOT NULL,
    ends_at timestamp NOT NULL,
    created_at timestamp NOT NULL,
    CONSTRAINT ck_pro_gift_month CHECK (ends_at = starts_at + interval '1 month')
);
CREATE INDEX idx_pro_gift_user_end ON public.pro_gift_grants (user_id, ends_at);

ALTER TABLE public.pro_gift_grants ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.pro_gift_grants FROM PUBLIC;
DO $$
DECLARE api_role text;
BEGIN
    FOR api_role IN SELECT rolname FROM pg_roles WHERE rolname IN ('anon', 'authenticated', 'service_role')
    LOOP
        EXECUTE format('REVOKE ALL ON public.pro_gift_grants FROM %I', api_role);
    END LOOP;
END $$;

-- Preserve the purchased period for receipts and refund policy. Only scheduling
-- and contract management use the deferred date.
ALTER TABLE public.subscriptions
    ADD COLUMN gift_deferred_until timestamp,
    ADD CONSTRAINT ck_subscription_gift_deferral CHECK (gift_deferred_until > service_end_at);
CREATE INDEX idx_subscriptions_status_effective_end ON public.subscriptions
    (status, (coalesce(gift_deferred_until, service_end_at)), subscription_id);

ALTER TABLE public.plan_operations
    ADD COLUMN gift_grant_id uuid REFERENCES public.pro_gift_grants(id),
    DROP CONSTRAINT ck_plan_operations_basis,
    ADD CONSTRAINT ck_plan_operations_basis CHECK (access_basis IN ('BETA','PRO','RESOURCE_GRANT','ADMIN','GIFT')),
    ADD CONSTRAINT ck_plan_operations_gift CHECK ((access_basis = 'GIFT') = (gift_grant_id IS NOT NULL));

ALTER TABLE public.plan_resource_grants
    ALTER COLUMN source_subscription_id DROP NOT NULL,
    ADD COLUMN source_gift_grant_id uuid REFERENCES public.pro_gift_grants(id),
    ADD CONSTRAINT ck_plan_resource_grants_source CHECK (num_nonnulls(source_subscription_id, source_gift_grant_id) = 1);

COMMIT;
