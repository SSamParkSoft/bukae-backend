-- Credit Policy v1 운영용 legacy 지갑 재초기화 (Supabase SQL Editor용).
--
-- 목적:
--   user_credits는 존재하지만 beta:v1:{userId} 버킷이 없는 기존 사용자의
--   legacy 크레딧 데이터만 제거한다. 다음 balance 요청에서 애플리케이션의
--   BetaCreditGrantService.ensureGranted가 정책값 3,000으로 새 원장을 만든다.
--
-- 중요:
--   이 파일 전체를 한 번에 실행한다. Supabase SQL Editor가 여러 문장을
--   서로 다른 연결에서 실행하면 TEMP TABLE이 사라져 오류가 날 수 있으므로,
--   모든 작업을 하나의 DO 블록에 넣었다.
--   반드시 OPS DB가 아닌 서비스 API DB에서 실행하고, CREDIT_INITIAL_GRANT=3000을
--   확인한다. 결제·구독·예약 데이터가 있으면 전체가 자동 ROLLBACK된다.

DO $legacy_credit_bootstrap$
DECLARE
    target_count bigint;
    allocation_count bigint;
    event_count bigint;
    bucket_count bigint;
    history_count bigint;
    wallet_count bigint;
    subscription_count bigint;
    subscription_period_count bigint;
    top_up_purchase_count bigint;
    open_credit_event_count bigint;
    reserved_bucket_count bigint;
    held_bucket_count bigint;
    existing_ledger_bucket_count bigint;
    existing_ledger_event_count bigint;
    existing_ledger_allocation_count bigint;
    mismatched_allocation_count bigint;
    remaining_core_count bigint;
    beta_target_count bigint;
BEGIN
    PERFORM set_config('lock_timeout', '5s', true);

    -- 신규 크레딧 쓰기와 결제/구독 authority의 경쟁을 막는다.
    LOCK TABLE
        public.user_credits,
        public.credit_buckets,
        public.credit_events,
        public.credit_allocations,
        public.credit_history,
        public.subscriptions,
        public.subscription_periods,
        public.top_up_purchases
    IN SHARE ROW EXCLUSIVE MODE;

    CREATE TEMP TABLE legacy_credit_bootstrap_targets (
        user_id uuid PRIMARY KEY
    ) ON COMMIT DROP;

    -- 이미 Beta v1을 지급받은 사용자는 보존한다.
    INSERT INTO legacy_credit_bootstrap_targets (user_id)
    SELECT wallet.user_id
    FROM public.user_credits wallet
    WHERE NOT EXISTS (
        SELECT 1
        FROM public.credit_buckets bucket
        WHERE bucket.grant_key = 'beta:v1:' || wallet.user_id::text
    );

    SELECT count(*) INTO target_count
    FROM legacy_credit_bootstrap_targets;
    SELECT count(*) INTO allocation_count
    FROM public.credit_allocations allocation
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = allocation.user_id;
    SELECT count(*) INTO event_count
    FROM public.credit_events event
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = event.user_id;
    SELECT count(*) INTO bucket_count
    FROM public.credit_buckets bucket
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = bucket.user_id;
    SELECT count(*) INTO history_count
    FROM public.credit_history history
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = history.user_id;
    SELECT count(*) INTO wallet_count
    FROM public.user_credits wallet
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = wallet.user_id;

    RAISE NOTICE 'legacy bootstrap targets=% allocations=% events=% buckets=% history=% wallets=%',
        target_count, allocation_count, event_count, bucket_count, history_count, wallet_count;

    -- 결제/구독 authority 또는 미정산 예약이 있으면 전체를 중단한다.
    SELECT count(*) INTO subscription_count
    FROM public.subscriptions subscription
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = subscription.user_id;

    SELECT count(*) INTO subscription_period_count
    FROM public.subscription_periods period
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = period.user_id;

    SELECT count(*) INTO top_up_purchase_count
    FROM public.top_up_purchases purchase
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = purchase.user_id;

    SELECT count(*) INTO open_credit_event_count
    FROM public.credit_events event
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = event.user_id
    WHERE event.status IN ('RESERVED', 'PARTIALLY_SETTLED');

    SELECT count(*) INTO reserved_bucket_count
    FROM public.credit_buckets bucket
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = bucket.user_id
    WHERE bucket.reserved_amount > 0;

    SELECT count(*) INTO held_bucket_count
    FROM public.credit_buckets bucket
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = bucket.user_id
    WHERE bucket.refund_held_amount > 0;

    -- Beta 버킷이 없더라도 PRO_PLAN/TOP_UP 등 새 원장이 있으면 legacy로
    -- 간주하지 않는다. 이런 사용자는 별도 reconciliation 대상이다.
    SELECT count(*) INTO existing_ledger_bucket_count
    FROM public.credit_buckets bucket
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = bucket.user_id;

    SELECT count(*) INTO existing_ledger_event_count
    FROM public.credit_events event
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = event.user_id;

    SELECT count(*) INTO existing_ledger_allocation_count
    FROM public.credit_allocations allocation
    JOIN legacy_credit_bootstrap_targets target ON target.user_id = allocation.user_id;

    SELECT count(*) INTO mismatched_allocation_count
    FROM public.credit_allocations allocation
    JOIN public.credit_events event ON event.event_id = allocation.credit_event_id
    JOIN public.credit_buckets bucket ON bucket.bucket_id = allocation.credit_bucket_id
    WHERE (
        EXISTS (SELECT 1 FROM legacy_credit_bootstrap_targets target WHERE target.user_id = allocation.user_id)
        OR EXISTS (SELECT 1 FROM legacy_credit_bootstrap_targets target WHERE target.user_id = event.user_id)
        OR EXISTS (SELECT 1 FROM legacy_credit_bootstrap_targets target WHERE target.user_id = bucket.user_id)
    )
      AND (event.user_id <> allocation.user_id OR bucket.user_id <> allocation.user_id);

    IF subscription_count <> 0
        OR subscription_period_count <> 0
        OR top_up_purchase_count <> 0
        OR open_credit_event_count <> 0
        OR reserved_bucket_count <> 0
        OR held_bucket_count <> 0
        OR existing_ledger_bucket_count <> 0
        OR existing_ledger_event_count <> 0
        OR existing_ledger_allocation_count <> 0
        OR mismatched_allocation_count <> 0 THEN
        RAISE EXCEPTION USING
            MESSAGE = format(
                'Legacy bootstrap aborted: subscriptions=%s, subscription_periods=%s, top_up_purchases=%s, open_credit_events=%s, reserved_buckets=%s, refund_held_buckets=%s, ledger_buckets=%s, ledger_events=%s, ledger_allocations=%s, mismatched_allocations=%s',
                subscription_count,
                subscription_period_count,
                top_up_purchase_count,
                open_credit_event_count,
                reserved_bucket_count,
                held_bucket_count,
                existing_ledger_bucket_count,
                existing_ledger_event_count,
                existing_ledger_allocation_count,
                mismatched_allocation_count
            ),
            HINT = 'ROLLBACK 후 해당 사용자의 결제/구독/예약 authority를 먼저 조사하십시오.';
    END IF;

    -- FK 참조 projection부터 원장/버킷/히스토리, 마지막으로 지갑을 삭제한다.
    DELETE FROM public.credit_allocations allocation
    USING legacy_credit_bootstrap_targets target
    WHERE allocation.user_id = target.user_id;

    DELETE FROM public.credit_events event
    USING legacy_credit_bootstrap_targets target
    WHERE event.user_id = target.user_id;

    DELETE FROM public.credit_buckets bucket
    USING legacy_credit_bootstrap_targets target
    WHERE bucket.user_id = target.user_id;

    DELETE FROM public.credit_history history
    USING legacy_credit_bootstrap_targets target
    WHERE history.user_id = target.user_id;

    DELETE FROM public.user_credits wallet
    USING legacy_credit_bootstrap_targets target
    WHERE wallet.user_id = target.user_id;

    SELECT
        (SELECT count(*) FROM public.user_credits wallet
         JOIN legacy_credit_bootstrap_targets target ON target.user_id = wallet.user_id)
        + (SELECT count(*) FROM public.credit_history history
           JOIN legacy_credit_bootstrap_targets target ON target.user_id = history.user_id)
        + (SELECT count(*) FROM public.credit_buckets bucket
           JOIN legacy_credit_bootstrap_targets target ON target.user_id = bucket.user_id)
        + (SELECT count(*) FROM public.credit_events event
           JOIN legacy_credit_bootstrap_targets target ON target.user_id = event.user_id)
        + (SELECT count(*) FROM public.credit_allocations allocation
           JOIN legacy_credit_bootstrap_targets target ON target.user_id = allocation.user_id)
    INTO remaining_core_count;

    SELECT count(*) INTO beta_target_count
    FROM legacy_credit_bootstrap_targets target
    JOIN public.credit_buckets bucket
      ON bucket.grant_key = 'beta:v1:' || target.user_id::text;

    IF remaining_core_count <> 0 OR beta_target_count <> 0 THEN
        RAISE EXCEPTION
            'Legacy bootstrap post-validation failed: remaining_core_rows=%, beta_target_rows=%',
            remaining_core_count, beta_target_count;
    END IF;

    RAISE NOTICE 'legacy bootstrap committed for % user(s); refresh balance to create 3,000-credit Beta ledger', target_count;
END
$legacy_credit_bootstrap$;
