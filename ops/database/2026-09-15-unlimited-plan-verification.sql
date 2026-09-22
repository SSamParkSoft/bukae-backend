-- Read-only post-cutover assertions. Does not require empty usage/payment tables.
BEGIN READ ONLY;
DO $$
BEGIN
    IF to_regclass('public.plan_operations') IS NULL
       OR to_regclass('public.plan_resource_grants') IS NULL THEN
        RAISE EXCEPTION 'Unlimited plan tables missing';
    END IF;
    IF EXISTS (
        SELECT 1 FROM pg_class
        WHERE oid IN ('public.plan_operations'::regclass, 'public.plan_resource_grants'::regclass)
          AND NOT relrowsecurity
    ) THEN
        RAISE EXCEPTION 'Unlimited plan tables must enable row level security';
    END IF;
    IF EXISTS (
        SELECT 1 FROM information_schema.tables WHERE table_schema = 'public'
        AND table_name IN ('user_credits', 'credit_history', 'credit_buckets',
                          'credit_events', 'credit_allocations', 'top_up_purchases', 'subscription_periods')
    ) THEN
        RAISE EXCEPTION 'Retired billing tables remain';
    END IF;
    IF EXISTS (
        SELECT 1 FROM information_schema.columns WHERE table_schema = 'public'
        AND table_name IN ('users', 'subscriptions', 'billing_renewal_attempts',
                          'reference_analyses', 'common_reference_analyses',
                          'benchmark_submissions', 'payment_transactions')
        AND (column_name LIKE '%credit%' OR column_name LIKE '%unlocked%'
             OR column_name IN ('beta_initial_grant_eligible', 'top_up_purchase_id'))
    ) THEN
        RAISE EXCEPTION 'Retired billing columns remain';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'users'
          AND column_name = 'beta_trial_eligible' AND is_nullable = 'NO'
    ) THEN
        RAISE EXCEPTION 'Beta trial eligibility column missing';
    END IF;
END $$;
SELECT 'unlimited-plan-schema-ok' AS result;
COMMIT;
