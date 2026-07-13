-- 개발/테스트 크레딧 전용 파괴적 초기화 스크립트.
-- 운영에서 실행하지 않는다. schema SQL 적용 및 별도 pg_dump 백업 후에만 실행한다.

\if :{?credit_reset_confirmation}
\else
    \echo 'credit_reset_confirmation 변수가 없습니다. 실행을 중단합니다.'
    SELECT 1 / 0 AS credit_reset_aborted;
    \quit
\endif

\if :{?expected_database}
\else
    \echo 'expected_database 변수가 없습니다. 실행을 중단합니다.'
    SELECT 1 / 0 AS credit_reset_aborted;
    \quit
\endif

SELECT :'credit_reset_confirmation' = 'RESET_DEV_TEST_CREDITS' AS reset_confirmed \gset
SELECT current_database() = :'expected_database' AS expected_database_matches,
       COALESCE(current_setting('app.credit_reset_marker', true), '') IN ('development', 'test', 'local') AS safe_database_marker,
       COALESCE(current_setting('app.credit_reset_marker', true), '') <> 'production' AS production_denied
\gset

\if :reset_confirmed
\else
    \echo '확인 문구가 일치하지 않습니다. 실행을 중단합니다.'
    SELECT 1 / 0 AS credit_reset_aborted;
    \quit
\endif

\if :expected_database_matches
\else
    \echo '현재 DB와 expected_database가 다릅니다. 실행을 중단합니다.'
    SELECT 1 / 0 AS credit_reset_aborted;
    \quit
\endif

\if :safe_database_marker
\else
    \echo 'DB-level app.credit_reset_marker가 development/test/local이 아닙니다.'
    SELECT 1 / 0 AS credit_reset_aborted;
    \quit
\endif

\if :production_denied
\else
    \echo 'production marker DB에서는 실행할 수 없습니다.'
    SELECT 1 / 0 AS credit_reset_aborted;
    \quit
\endif

SELECT current_database() AS database_name,
       current_setting('app.credit_reset_marker', true) AS credit_reset_marker;

SELECT 'credit_allocations' AS table_name, count(*) AS row_count FROM public.credit_allocations
UNION ALL
SELECT 'credit_events', count(*) FROM public.credit_events
UNION ALL
SELECT 'credit_buckets', count(*) FROM public.credit_buckets
UNION ALL
SELECT 'credit_history', count(*) FROM public.credit_history
UNION ALL
SELECT 'user_credits', count(*) FROM public.user_credits;

BEGIN;

SET LOCAL lock_timeout = '5s';

-- 참조하는 projection부터 원장/버킷, 마지막으로 지갑 순서로 삭제한다.
DELETE FROM public.credit_allocations;
DELETE FROM public.credit_events;
DELETE FROM public.credit_buckets;
DELETE FROM public.credit_history;
DELETE FROM public.user_credits;

COMMIT;

SELECT 'credit_allocations' AS table_name, count(*) AS row_count FROM public.credit_allocations
UNION ALL
SELECT 'credit_events', count(*) FROM public.credit_events
UNION ALL
SELECT 'credit_buckets', count(*) FROM public.credit_buckets
UNION ALL
SELECT 'credit_history', count(*) FROM public.credit_history
UNION ALL
SELECT 'user_credits', count(*) FROM public.user_credits;
