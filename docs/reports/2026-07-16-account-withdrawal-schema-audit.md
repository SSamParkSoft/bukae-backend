# Account withdrawal schema audit (read-only)

## Result

**BLOCKED: target Supabase/PostgreSQL was not queried.** No `POSTGRES_*`, `DATABASE_URL`,
`SUPABASE_URL`, or service-key environment value is available in this lane; `psql` is not
installed and local ports 5432/6543 are closed. No DDL, account-withdrawal implementation,
or database write was attempted. GitHub Actions secret names are known only as deployment
configuration (`DB_HOST`, `DB_NAME`, `DB_PASSWORD`, `DB_PORT`, `DB_USER`, `SUPABASE_URL`,
`SUPABASE_KEY`); values must be supplied by an authorized operator.

## Required operator query (run in the target SQL editor)

Run read-only (`BEGIN READ ONLY; ... ROLLBACK;`) and return metadata/aggregates only; redact
user values and tokens. Before the PII probe, confirm its JSONB surfaces exist:

```sql
SELECT table_name
FROM information_schema.tables
WHERE table_schema = 'public'
  AND table_name IN ('generated_artifacts','generation_views','project_workflow_outbox')
ORDER BY table_name;
```

```sql
SELECT table_name, column_name, data_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('users','projects','refresh_tokens','subscriptions',
    'subscription_periods','payment_transactions','top_up_purchases',
    'user_credits','credit_buckets','credit_events','credit_allocations','credit_history')
ORDER BY table_name, ordinal_position;

SELECT tc.table_name, kcu.column_name, ccu.table_name AS referenced_table,
       ccu.column_name AS referenced_column, tc.constraint_name, rc.delete_rule
FROM information_schema.table_constraints tc
JOIN information_schema.key_column_usage kcu
  ON tc.constraint_name=kcu.constraint_name AND tc.constraint_schema=kcu.constraint_schema
JOIN information_schema.constraint_column_usage ccu
  ON tc.constraint_name=ccu.constraint_name AND tc.constraint_schema=ccu.constraint_schema
JOIN information_schema.referential_constraints rc
  ON tc.constraint_name=rc.constraint_name AND tc.constraint_schema=rc.constraint_schema
WHERE tc.constraint_type='FOREIGN KEY'
  AND (ccu.table_name IN ('users','projects') OR tc.table_name IN
    ('refresh_tokens','subscriptions','subscription_periods','payment_transactions',
     'top_up_purchases','user_credits','credit_buckets','credit_events',
     'credit_allocations','credit_history'))
ORDER BY referenced_table, tc.table_name, tc.constraint_name;

SELECT status, count(*) FROM public.users GROUP BY status ORDER BY status;
SELECT status, count(*) FROM public.projects GROUP BY status ORDER BY status;
SELECT status, count(*) FROM public.subscriptions GROUP BY status ORDER BY status;
SELECT status, count(*) FROM public.payment_transactions GROUP BY status ORDER BY status;
SELECT status, count(*) FROM public.top_up_purchases GROUP BY status ORDER BY status;
SELECT status, count(*) FROM public.credit_events GROUP BY status ORDER BY status;

SELECT surface, count(*) AS pii_hits
FROM (
  SELECT 'generated_artifacts.metadata' AS surface FROM public.generated_artifacts
   WHERE metadata::text ~* '(email|phone|providerId|access_token)'
  UNION ALL
  SELECT 'generation_views.artifact_manifest' FROM public.generation_views
   WHERE artifact_manifest::text ~* '(email|phone|providerId|access_token)'
  UNION ALL
  SELECT 'project_workflow_outbox.payload' FROM public.project_workflow_outbox
   WHERE payload::text ~* '(email|phone|providerId|access_token)'
) pii
GROUP BY surface ORDER BY surface;
```

## Pass/fail gate

Pass only if all listed tables/UUID keys exist; every project child is `ON DELETE CASCADE`
or has an exact repository delete step; billing/refund FK rules are recorded; JSONB PII
matches are zero or have a named scrub owner; and every live status maps to a Java enum.
Any uncovered project child FK or unexplained JSONB identity data is a **FAIL/STOP**: revise
cleanup order before any lifecycle DDL. The query result is the missing prerequisite for the
next task; this report intentionally contains no production schema conclusion.

## Local evidence inspected

`api-server/src/main/resources/application.properties` requires `POSTGRES_*` JDBC variables
and `ddl-auto=validate`; `ops/database/README.md` requires manual DDL then validation. Local
SQL files show payment FKs use `ON DELETE RESTRICT`, while top-up user FK uses `CASCADE`; live
constraints remain unverified until the operator query is returned.
