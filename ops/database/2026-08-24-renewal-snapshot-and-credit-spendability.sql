-- Planned production migration only. Do not execute before separate user approval.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE public.billing_renewal_attempts
    ADD COLUMN IF NOT EXISTS renewal_amount_krw bigint NULL,
    ADD COLUMN IF NOT EXISTS renewal_monthly_credits bigint NULL,
    ADD COLUMN IF NOT EXISTS renewal_term_months integer NULL,
    ADD COLUMN IF NOT EXISTS renewal_period_count integer NULL,
    ADD COLUMN IF NOT EXISTS renewal_refund_per_period_krw bigint NULL,
    ADD COLUMN IF NOT EXISTS renewal_policy_version varchar(30) NULL,
    ADD COLUMN IF NOT EXISTS reconciliation_claim_token uuid NULL,
    ADD COLUMN IF NOT EXISTS reconciliation_claimed_at timestamp NULL,
    ADD COLUMN IF NOT EXISTS reconciliation_attempt_count integer NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS reconciliation_last_error_code varchar(100) NULL;

ALTER TABLE public.credit_events
    ADD COLUMN IF NOT EXISTS reference_recovery_state varchar(32) NULL,
    ADD COLUMN IF NOT EXISTS reference_recovery_claim_token uuid NULL,
    ADD COLUMN IF NOT EXISTS reference_recovery_claimed_at timestamp NULL,
    ADD COLUMN IF NOT EXISTS reference_recovery_attempt_count integer NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS reference_recovery_terminal_at timestamp NULL;

DO $$
DECLARE
    actual_columns text[];
    actual_predicate text;
    actual_method text;
    actual_unique boolean;
    actual_valid boolean;
    actual_ready boolean;
    actual_table regclass;
    normalized_predicate text;
BEGIN
    IF to_regclass('public.idx_billing_renewal_attempts_review_claim') IS NULL THEN
        EXECUTE 'CREATE INDEX idx_billing_renewal_attempts_review_claim ON public.billing_renewal_attempts (status, reconciliation_claimed_at, original_due_at, renewal_attempt_id) WHERE status = ''REVIEW_REQUIRED''';
    END IF;
    SELECT array_agg(a.attname ORDER BY k.ordinality), pg_get_expr(i.indpred, i.indrelid),
           am.amname, i.indisunique, i.indisvalid, i.indisready, i.indrelid
      INTO actual_columns, actual_predicate, actual_method, actual_unique, actual_valid,
           actual_ready, actual_table
      FROM pg_index i
      JOIN pg_class ic ON ic.oid=i.indexrelid
      JOIN pg_am am ON am.oid=ic.relam
      JOIN unnest(i.indkey) WITH ORDINALITY k(attnum, ordinality) ON k.ordinality <= i.indnkeyatts
      JOIN pg_attribute a ON a.attrelid=i.indrelid AND a.attnum=k.attnum
     WHERE i.indexrelid='public.idx_billing_renewal_attempts_review_claim'::regclass
     GROUP BY i.indexrelid, i.indpred, i.indrelid, am.amname,
              i.indisunique, i.indisvalid, i.indisready;
    normalized_predicate := regexp_replace(lower(coalesce(actual_predicate,'')), '[[:space:]()]', '', 'g');
    IF actual_table <> 'public.billing_renewal_attempts'::regclass
       OR actual_method <> 'btree'
       OR actual_unique
       OR NOT actual_valid
       OR NOT actual_ready
       OR actual_columns IS DISTINCT FROM ARRAY['status','reconciliation_claimed_at','original_due_at','renewal_attempt_id']
       OR normalized_predicate NOT IN ('status=''review_required''::character varying', 'status::text=''review_required''::text') THEN
        RAISE EXCEPTION 'idx_billing_renewal_attempts_review_claim definition mismatch: table=% method=% unique=% valid=% ready=% columns=% predicate=%', actual_table, actual_method, actual_unique, actual_valid, actual_ready, actual_columns, actual_predicate;
    END IF;
END $$;

COMMIT;

-- Required read-only validation after COMMIT.
SELECT column_name, data_type, is_nullable, character_maximum_length
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name = 'billing_renewal_attempts'
  AND column_name IN (
      'renewal_amount_krw', 'renewal_monthly_credits', 'renewal_term_months',
      'renewal_period_count', 'renewal_refund_per_period_krw', 'renewal_policy_version',
      'reconciliation_claim_token', 'reconciliation_claimed_at', 'reconciliation_attempt_count',
      'reconciliation_last_error_code')
ORDER BY column_name;

SELECT column_name, data_type, is_nullable, character_maximum_length
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name = 'credit_events'
  AND column_name IN (
      'reference_recovery_state', 'reference_recovery_claim_token',
      'reference_recovery_claimed_at', 'reference_recovery_attempt_count',
      'reference_recovery_terminal_at')
ORDER BY column_name;

SELECT indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public'
  AND tablename = 'billing_renewal_attempts'
  AND indexname = 'idx_billing_renewal_attempts_review_claim';

-- Forward-only release rule: this file deliberately has no DROP statements.
-- After any non-null snapshot/claim is committed, keep the additive columns/index
-- and roll forward with compatible application code.
SELECT count(*) AS rollback_blockers
FROM public.billing_renewal_attempts
WHERE renewal_amount_krw IS NOT NULL
   OR renewal_monthly_credits IS NOT NULL
   OR renewal_term_months IS NOT NULL
   OR renewal_period_count IS NOT NULL
   OR renewal_refund_per_period_krw IS NOT NULL
   OR renewal_policy_version IS NOT NULL
   OR reconciliation_claim_token IS NOT NULL
   OR reconciliation_claimed_at IS NOT NULL
   OR reconciliation_attempt_count <> 0
   OR reconciliation_last_error_code IS NOT NULL;

SELECT count(*) AS reference_recovery_rollback_blockers
FROM public.credit_events
WHERE reference_recovery_state IS NOT NULL
   OR reference_recovery_claim_token IS NOT NULL
   OR reference_recovery_claimed_at IS NOT NULL
   OR reference_recovery_attempt_count <> 0
   OR reference_recovery_terminal_at IS NOT NULL;
