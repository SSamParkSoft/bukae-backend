-- One-time guarded repair for legacy reference_analyses.duration_sec.
--
-- This is a manual operation. It is intentionally not run by application
-- startup or CI. It only accepts the known legacy double precision shape and
-- aborts before ALTER TABLE when any value would be rounded, rejected by the
-- application contract, or exceed numeric(8,3).
BEGIN;

SET LOCAL lock_timeout = '5s';

DO $$
DECLARE
    actual_type text;
    unsafe_row_count bigint;
BEGIN
    IF to_regclass('public.reference_analyses') IS NULL THEN
        RAISE EXCEPTION 'reference_analyses table is missing';
    END IF;

    SELECT format_type(attribute.atttypid, attribute.atttypmod)
      INTO actual_type
      FROM pg_attribute AS attribute
     WHERE attribute.attrelid = 'public.reference_analyses'::regclass
       AND attribute.attname = 'duration_sec'
       AND attribute.attnum > 0
       AND NOT attribute.attisdropped;

    IF actual_type IS NULL THEN
        RAISE EXCEPTION 'reference_analyses.duration_sec column is missing';
    END IF;

    IF actual_type <> 'double precision' THEN
        RAISE EXCEPTION 'expected reference_analyses.duration_sec to be double precision, found %', actual_type;
    END IF;

    SELECT count(*)
      INTO unsafe_row_count
      FROM public.reference_analyses
     WHERE duration_sec IS NOT NULL
       AND (
           duration_sec::text IN ('NaN', 'Infinity', '-Infinity')
           OR duration_sec <= 0
           OR duration_sec > 180
           OR CASE
               WHEN duration_sec::text IN ('NaN', 'Infinity', '-Infinity') THEN true
               ELSE duration_sec::numeric <> round(duration_sec::numeric, 3)
           END
       );

    IF unsafe_row_count > 0 THEN
        RAISE EXCEPTION
            'refusing duration_sec conversion: % row(s) are invalid or not exactly representable at scale 3',
            unsafe_row_count;
    END IF;
END
$$;

ALTER TABLE public.reference_analyses
    ALTER COLUMN duration_sec TYPE numeric(8,3)
    USING duration_sec::numeric;

DO $$
DECLARE
    actual_type text;
BEGIN
    SELECT format_type(attribute.atttypid, attribute.atttypmod)
      INTO actual_type
      FROM pg_attribute AS attribute
     WHERE attribute.attrelid = 'public.reference_analyses'::regclass
       AND attribute.attname = 'duration_sec'
       AND attribute.attnum > 0
       AND NOT attribute.attisdropped;

    IF actual_type <> 'numeric(8,3)' THEN
        RAISE EXCEPTION 'duration_sec conversion verification failed: found %', actual_type;
    END IF;
END
$$;

COMMIT;
