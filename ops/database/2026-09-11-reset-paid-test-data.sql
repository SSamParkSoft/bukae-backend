-- One-time, user-authorized TEST payment reset. Target: Supabase bukae.
-- Preserves accounts, Beta, completed results and historical credit references.
-- Includes the explicitly authorized stale August generation reservation.
-- No provider refund/cancellation requests. No future expiry policy changes.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';
SET LOCAL search_path = public, pg_catalog;

LOCK TABLE users, projects, generation_requests, project_views, generation_views,
  reference_analyses, common_reference_analyses, reference_guide_generation_operations,
  billing_checkout_sessions, billing_payment_methods, subscriptions, subscription_periods,
  top_up_purchases, payment_transactions, billing_renewal_attempts, billing_webhook_events,
  user_credits, credit_events, credit_allocations, credit_buckets, credit_history
  IN SHARE ROW EXCLUSIVE MODE;

DO $reset$
DECLARE
  old_event constant uuid := 'a2b28ae9-b406-40c7-8921-4b0f1be4c8d0';
  old_generation constant uuid := '1cf0b6a8-7143-4880-bfaf-c776da33bc84';
  old_project constant uuid := '6097fb6a-88c2-4a06-b8a8-de7805543890';
  e credit_events%ROWTYPE;
  a credit_allocations%ROWTYPE;
  b credit_buckets%ROWTYPE;
  current_balance bigint;
  history_id bigint;
  expiry_event uuid;
  expired_total bigint := 0;
  t text;
  before_hashes jsonb := '{}'::jsonb;
  digest text;
  beta_before text;
  other_projects_before text;
  other_generations_before text;
  beta_events_before text;
  beta_allocations_before text;
BEGIN
  -- Abort on new purchases, reservations, active payment processing, or drift.
  IF (SELECT count(*) FROM credit_buckets WHERE bucket_type <> 'BETA') <> 12
    OR (SELECT count(*) FROM subscriptions) <> 10
    OR (SELECT count(*) FROM top_up_purchases) <> 15
    OR (SELECT count(*) FROM payment_transactions) <> 13
    OR (SELECT count(*) FROM billing_renewal_attempts) <> 2
    OR (SELECT count(*) FROM billing_payment_methods) <> 9
    OR (SELECT count(*) FROM billing_checkout_sessions) <> 66
    OR (SELECT coalesce(sum(available_amount),0) FROM credit_buckets WHERE bucket_type <> 'BETA') <> 18100
    OR EXISTS (SELECT 1 FROM credit_buckets WHERE bucket_type <> 'BETA' AND refund_held_amount <> 0)
    OR EXISTS (SELECT 1 FROM billing_renewal_attempts WHERE status NOT IN ('SUCCEEDED','REVIEW_REQUIRED') OR reconciliation_claim_token IS NOT NULL)
    OR EXISTS (SELECT 1 FROM billing_checkout_sessions WHERE status NOT IN ('CREATED','PAID','FAILED'))
    OR EXISTS (SELECT 1 FROM payment_transactions WHERE status NOT IN ('PAID','REVIEW_REQUIRED'))
    OR EXISTS (SELECT 1 FROM subscriptions WHERE status NOT IN ('ACTIVE','ENDED','REFUNDED'))
    OR EXISTS (SELECT 1 FROM top_up_purchases WHERE status NOT IN ('CREATED','PAID'))
    OR EXISTS (SELECT 1 FROM user_credits w WHERE w.balance <> (SELECT coalesce(sum(available_amount),0) FROM credit_buckets WHERE user_id=w.user_id))
  THEN RAISE EXCEPTION 'Inventory changed; reset aborted'; END IF;

  SELECT * INTO STRICT e FROM credit_events WHERE event_id=old_event;
  SELECT * INTO STRICT a FROM credit_allocations WHERE credit_event_id=old_event;
  SELECT * INTO STRICT b FROM credit_buckets WHERE bucket_id=a.credit_bucket_id;
  IF e.status <> 'RESERVED' OR e.event_type <> 'RESERVATION'
    OR e.requested_amount <> 600 OR e.committed_amount <> 0 OR e.released_amount <> 0
    OR e.reference_id IS DISTINCT FROM old_generation
    OR a.allocated_amount <> 600 OR a.committed_amount <> 0 OR a.released_amount <> 0
    OR b.bucket_type <> 'PRO_PLAN' OR b.reserved_amount <> 600
    OR a.user_id <> e.user_id OR b.user_id <> e.user_id
    OR (SELECT coalesce(sum(reserved_amount),0) FROM credit_buckets WHERE bucket_type <> 'BETA') <> 600
    OR EXISTS (SELECT 1 FROM credit_events x JOIN credit_allocations y ON y.credit_event_id=x.event_id
      JOIN credit_buckets z ON z.bucket_id=y.credit_bucket_id
      WHERE z.bucket_type <> 'BETA' AND x.status <> 'SETTLED' AND x.event_id <> old_event)
    OR NOT EXISTS (SELECT 1 FROM generation_requests WHERE generation_request_id=old_generation
      AND project_id=old_project AND status='PREPARING' AND updated_at < timestamp '2026-08-19')
    OR NOT EXISTS (SELECT 1 FROM projects WHERE project_id=old_project AND user_id=e.user_id
      AND status='GENERATION_IN_PROGRESS' AND updated_at < timestamp '2026-08-19')
  THEN RAISE EXCEPTION 'Stale reservation changed; reset aborted'; END IF;

  FOREACH t IN ARRAY ARRAY['users','reference_analyses','common_reference_analyses',
      'reference_guide_generation_operations','billing_webhook_events'] LOOP
    EXECUTE format('SELECT md5(coalesce(string_agg(md5(to_jsonb(x)::text), '''' ORDER BY md5(to_jsonb(x)::text)), '''')) FROM %I x',t) INTO digest;
    before_hashes := before_hashes || jsonb_build_object(t,digest);
  END LOOP;
  SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY bucket_id),'')) INTO beta_before FROM credit_buckets x WHERE bucket_type='BETA';
  SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY project_id),'')) INTO other_projects_before FROM projects x WHERE project_id<>old_project;
  SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY generation_request_id),'')) INTO other_generations_before FROM generation_requests x WHERE generation_request_id<>old_generation;
  SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY event_id),'')) INTO beta_events_before FROM credit_events x WHERE EXISTS
    (SELECT 1 FROM credit_allocations ca JOIN credit_buckets cb ON cb.bucket_id=ca.credit_bucket_id WHERE ca.credit_event_id=x.event_id AND cb.bucket_type='BETA');
  SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY allocation_id),'')) INTO beta_allocations_before FROM credit_allocations x WHERE EXISTS
    (SELECT 1 FROM credit_buckets cb WHERE cb.bucket_id=x.credit_bucket_id AND cb.bucket_type='BETA');

  -- Terminal fences precede release. Retain the test records, never delete results.
  UPDATE projects SET status='CANCELLED',last_error_code='PROJECT_CANCELLED',
    last_error_message='유료 테스트 데이터 초기화',updated_at=now() WHERE project_id=old_project;
  UPDATE generation_requests SET status='CANCELLED',updated_at=now() WHERE generation_request_id=old_generation;
  UPDATE project_views SET status='CANCELLED',generation_status='CANCELLED',
    last_summary='유료 테스트 데이터 초기화',last_failure_category=NULL,last_failure_source=NULL,
    last_failure_summary=NULL,last_failure_retryable=NULL,last_failure_occurred_at=NULL,
    last_failure_suggested_action=NULL,updated_at=now() WHERE project_id=old_project;
  UPDATE generation_views SET generation_status='CANCELLED',updated_at=now() WHERE generation_request_id=old_generation;

  UPDATE credit_allocations SET committed_amount=0,released_amount=600,version=version+1,updated_at=now() WHERE allocation_id=a.allocation_id;
  UPDATE credit_events SET status='SETTLED',committed_amount=0,released_amount=600,
    settlement_reason='CANCELLED',settled_at=now(),version=version+1,updated_at=now() WHERE event_id=old_event;
  UPDATE credit_buckets SET reserved_amount=0,available_amount=available_amount+600,
    version=version+1,updated_at=now() WHERE bucket_id=b.bucket_id;
  SELECT balance+600 INTO STRICT current_balance FROM user_credits WHERE user_id=e.user_id;
  INSERT INTO credit_history(user_id,reference_id,amount,balance_snapshot,type,status,description,created_at)
    VALUES(e.user_id,old_generation,600,current_balance,'REFUND','SUCCESS','유료 테스트 예약 초기화',now()) RETURNING id INTO history_id;
  UPDATE user_credits SET balance=current_balance,last_history_id=history_id,version=version+1,updated_at=now() WHERE user_id=e.user_id;

  FOR b IN SELECT * FROM credit_buckets WHERE bucket_type IN ('PRO_PLAN','TOP_UP') AND available_amount>0 ORDER BY user_id,bucket_id LOOP
    SELECT balance-b.available_amount INTO STRICT current_balance FROM user_credits WHERE user_id=b.user_id;
    expiry_event := gen_random_uuid();
    INSERT INTO credit_history(user_id,reference_id,amount,balance_snapshot,type,status,description,created_at)
      VALUES(b.user_id,b.bucket_id,-b.available_amount,current_balance,'USE','SUCCESS','유료 테스트 크레딧 초기화',now()) RETURNING id INTO history_id;
    INSERT INTO credit_events(event_id,user_id,event_type,status,requested_amount,committed_amount,released_amount,
      balance_snapshot,idempotency_key,reference_id,description,settlement_reason,settled_at,created_at,updated_at)
      VALUES(expiry_event,b.user_id,'EXPIRY','SETTLED',b.available_amount,b.available_amount,0,current_balance,
        'paid-test-reset:2026-09-11:'||b.bucket_id,b.bucket_id,'유료 테스트 크레딧 초기화','SUCCESS',now(),now(),now());
    INSERT INTO credit_allocations(allocation_id,user_id,credit_event_id,credit_bucket_id,allocated_amount,committed_amount,released_amount,created_at,updated_at)
      VALUES(gen_random_uuid(),b.user_id,expiry_event,b.bucket_id,b.available_amount,b.available_amount,0,now(),now());
    UPDATE user_credits SET balance=current_balance,last_history_id=history_id,version=version+1,updated_at=now() WHERE user_id=b.user_id;
    expired_total := expired_total+b.available_amount;
  END LOOP;
  UPDATE credit_buckets SET available_amount=0,expires_at=least(coalesce(expires_at,now()::timestamp),now()::timestamp),
    version=version+1,updated_at=now() WHERE bucket_type IN ('PRO_PLAN','TOP_UP');

  DELETE FROM billing_renewal_attempts;
  DELETE FROM payment_transactions;
  DELETE FROM top_up_purchases;
  DELETE FROM subscriptions; -- subscription_periods CASCADE
  DELETE FROM billing_payment_methods;
  DELETE FROM billing_checkout_sessions;

  IF expired_total<>18700 OR EXISTS(SELECT 1 FROM credit_buckets WHERE bucket_type<>'BETA' AND available_amount+reserved_amount+refund_held_amount<>0)
    OR EXISTS(SELECT 1 FROM user_credits w WHERE w.balance<>(SELECT coalesce(sum(available_amount),0) FROM credit_buckets WHERE user_id=w.user_id))
    OR EXISTS(SELECT 1 FROM subscription_periods)
  THEN RAISE EXCEPTION 'Reset postcondition failed'; END IF;
  FOREACH t IN ARRAY ARRAY['users','reference_analyses','common_reference_analyses',
      'reference_guide_generation_operations','billing_webhook_events'] LOOP
    EXECUTE format('SELECT md5(coalesce(string_agg(md5(to_jsonb(x)::text), '''' ORDER BY md5(to_jsonb(x)::text)), '''')) FROM %I x',t) INTO digest;
    IF digest IS DISTINCT FROM before_hashes->>t THEN RAISE EXCEPTION 'Preserved table changed: %',t; END IF;
  END LOOP;
  IF beta_before IS DISTINCT FROM (SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY bucket_id),'')) FROM credit_buckets x WHERE bucket_type='BETA')
    OR other_projects_before IS DISTINCT FROM (SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY project_id),'')) FROM projects x WHERE project_id<>old_project)
    OR other_generations_before IS DISTINCT FROM (SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY generation_request_id),'')) FROM generation_requests x WHERE generation_request_id<>old_generation)
    OR beta_events_before IS DISTINCT FROM (SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY event_id),'')) FROM credit_events x WHERE EXISTS
      (SELECT 1 FROM credit_allocations ca JOIN credit_buckets cb ON cb.bucket_id=ca.credit_bucket_id WHERE ca.credit_event_id=x.event_id AND cb.bucket_type='BETA'))
    OR beta_allocations_before IS DISTINCT FROM (SELECT md5(coalesce(string_agg(to_jsonb(x)::text,'' ORDER BY allocation_id),'')) FROM credit_allocations x WHERE EXISTS
      (SELECT 1 FROM credit_buckets cb WHERE cb.bucket_id=x.credit_bucket_id AND cb.bucket_type='BETA'))
  THEN RAISE EXCEPTION 'Preservation postcondition failed'; END IF;
END $reset$;
COMMIT;
