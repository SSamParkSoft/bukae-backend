-- Apply successfully before deploying API queries that read result_schema_version.
-- PostgreSQL 17 stores/backfills this expression with an ACCESS EXCLUSIVE table rewrite.
-- Bounded waits fail the transaction; keep the old API running if installation fails.
BEGIN;

SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

ALTER TABLE public.reference_analyses
    ADD COLUMN IF NOT EXISTS result_schema_version text
    GENERATED ALWAYS AS (result_payload ->> 'schemaVersion') STORED;

-- IF NOT EXISTS must not silently accept a writable or differently generated column.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_attribute attribute
        JOIN pg_attrdef definition
          ON definition.adrelid = attribute.attrelid
         AND definition.adnum = attribute.attnum
        WHERE attribute.attrelid = 'public.reference_analyses'::regclass
          AND attribute.attname = 'result_schema_version'
          AND NOT attribute.attisdropped
          AND attribute.attgenerated = 's'
          AND attribute.atttypid = 'text'::regtype
          AND pg_get_expr(definition.adbin, definition.adrelid)
              = '(result_payload ->> ''schemaVersion''::text)'
    ) THEN
        RAISE EXCEPTION 'result_schema_version must be the expected stored generated text column';
    END IF;
END $$;

COMMIT;
