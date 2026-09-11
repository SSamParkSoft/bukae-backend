-- Additive one-time refund provider state. Apply after the existing credit and
-- service-pass migrations; legacy rows remain valid with a NULL state.
BEGIN;
SET LOCAL lock_timeout = '5s';

ALTER TABLE public.top_up_purchases
    ADD COLUMN IF NOT EXISTS refund_provider_status varchar(30);

ALTER TABLE public.top_up_purchases
    DROP CONSTRAINT IF EXISTS ck_top_up_purchases_refund_provider_status;
ALTER TABLE public.top_up_purchases
    ADD CONSTRAINT ck_top_up_purchases_refund_provider_status CHECK (
        refund_provider_status IS NULL OR refund_provider_status IN
        ('PREPARED','CALL_STARTED','SUCCEEDED','FAILED','UNKNOWN'));

CREATE INDEX IF NOT EXISTS idx_top_up_purchases_refund_provider
    ON public.top_up_purchases (refund_provider_status, updated_at, purchase_id)
    WHERE refund_provider_status IS NOT NULL;

COMMIT;
