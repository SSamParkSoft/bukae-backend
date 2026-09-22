-- Apply before deploying backend code that persists access_basis = 'ADMIN'.
BEGIN;

SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

ALTER TABLE public.plan_operations
    DROP CONSTRAINT IF EXISTS ck_plan_operations_basis;

ALTER TABLE public.plan_operations
    ADD CONSTRAINT ck_plan_operations_basis
        CHECK (access_basis IN ('BETA', 'PRO', 'RESOURCE_GRANT', 'ADMIN'));

COMMIT;
