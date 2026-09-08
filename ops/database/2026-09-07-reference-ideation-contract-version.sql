-- Prepared manual handoff; production execution requires separate explicit approval.
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE public.common_reference_analyses IN SHARE ROW EXCLUSIVE MODE;
DO $migration$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='common_reference_analyses' AND column_name='contract_version') THEN
        RAISE EXCEPTION 'reference ideation migration requires contract_version';
    END IF;
    IF EXISTS (SELECT 1 FROM public.common_reference_analyses WHERE contract_version IS NOT NULL AND contract_version NOT IN ('reference-common.v2','reference-common.v3','reference-ideation.v1')) THEN
        RAISE EXCEPTION 'unsupported common contract version';
    END IF;
    ALTER TABLE public.common_reference_analyses DROP CONSTRAINT IF EXISTS ck_common_reference_analyses_contract_version;
    ALTER TABLE public.common_reference_analyses ADD CONSTRAINT ck_common_reference_analyses_contract_version
        CHECK (contract_version IS NULL OR contract_version IN ('reference-common.v2','reference-common.v3','reference-ideation.v1'));
END;
$migration$;
COMMIT;
