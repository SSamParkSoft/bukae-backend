-- 1. [진단] 현재 락을 걸고 있는 범인(PID)과 쿼리 확인
-- (내가 실행하려는 DROP/ALTER가 왜 멈춰있는지 확인용)
SELECT 
    pid, 
    usename, 
    application_name, 
    state, 
    query_start, 
    wait_event_type, 
    wait_event, 
    query
FROM pg_stat_activity 
WHERE state != 'idle' 
  AND pid <> pg_backend_pid(); -- 내 쿼리는 제외

-- 2. [해결] 특정 DB에 붙은 *모든* 연결 강제 종료 (가장 확실)
-- ⚠️ 주의: 실행 시 현재 접속 중인 다른 쿼리 툴 연결도 끊길 수 있음.
-- ⚠️ 권한: 이 쿼리는 'Superuser'(postgres) 권한으로 실행해야 가장 효과적입니다.
--         (본인 계정 소유의 연결은 본인이 끊을 수 있음)

SELECT pg_terminate_backend(pid)
FROM pg_stat_activity
WHERE datname = 'postgres' -- ❗️여기에 실제 DB 이름(예: bukae_db)을 넣으세요!
  AND pid <> pg_backend_pid(); -- 나 자신(이 쿼리를 실행하는 세션)은 살려둠
