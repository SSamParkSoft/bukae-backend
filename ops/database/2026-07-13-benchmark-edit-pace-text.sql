-- benchmark 분석의 설명형 edit_pace 값을 손실 없이 저장하기 위한 운영 DDL.
-- psql의 ON_ERROR_STOP=1로 실행해야 오류 시 후속 문장을 실행하지 않는다.

-- 사전 확인: public 스키마에 두 컬럼이 모두 존재하고 현재 타입이 예상 범위인지 확인한다.
SELECT table_name,
       column_name,
       data_type,
       character_maximum_length
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('benchmark_analyses', 'benchmark_analysis_views')
  AND column_name = 'edit_pace'
ORDER BY table_name;

BEGIN;

SET LOCAL lock_timeout = '5s';

-- 예상하지 않은 스키마에서 DDL을 실행하지 않는다. 재실행 시 text 타입도 허용한다.
DO $$
DECLARE
    matching_column_count integer;
    unexpected_type_count integer;
BEGIN
    SELECT count(*),
           count(*) FILTER (WHERE data_type NOT IN ('character varying', 'text'))
    INTO matching_column_count, unexpected_type_count
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND table_name IN ('benchmark_analyses', 'benchmark_analysis_views')
      AND column_name = 'edit_pace';

    IF matching_column_count <> 2 THEN
        RAISE EXCEPTION
            'Expected two public edit_pace columns, found %', matching_column_count;
    END IF;

    IF unexpected_type_count <> 0 THEN
        RAISE EXCEPTION
            'Unexpected edit_pace column type found; aborting migration';
    END IF;
END
$$;

ALTER TABLE public.benchmark_analyses
    ALTER COLUMN edit_pace TYPE text;

ALTER TABLE public.benchmark_analysis_views
    ALTER COLUMN edit_pace TYPE text;

-- 사후 확인: 두 행 모두 data_type=text, character_maximum_length=NULL이어야 한다.
SELECT table_name,
       column_name,
       data_type,
       character_maximum_length
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('benchmark_analyses', 'benchmark_analysis_views')
  AND column_name = 'edit_pace'
ORDER BY table_name;

COMMIT;
