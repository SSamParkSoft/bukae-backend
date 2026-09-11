package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditBucket;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface SpendableCreditPoolRepository extends JpaRepository<CreditBucket, UUID> {
    @Query(value = """
            SELECT b.* FROM credit_buckets b WHERE b.user_id=:userId AND b.available_amount>0 AND b.refund_held_amount=0
            AND (b.expires_at IS NULL OR b.expires_at>:now) AND (b.bucket_type IN ('BETA','TOP_UP') OR (b.bucket_type='PRO_PLAN' AND 1=(SELECT count(*) FROM credit_events e JOIN credit_allocations a ON a.credit_event_id=e.event_id JOIN subscription_periods p ON p.subscription_period_id=e.reference_id JOIN subscriptions s ON s.subscription_id=p.subscription_id WHERE a.credit_bucket_id=b.bucket_id AND e.user_id=b.user_id AND a.user_id=b.user_id AND p.user_id=b.user_id AND s.user_id=b.user_id AND e.event_type='GRANT' AND e.status='SETTLED' AND e.settlement_reason='SUCCESS' AND e.idempotency_key=b.grant_key AND b.grant_key='plan:v1:'||p.subscription_id||':'||p.period_index AND e.requested_amount=e.committed_amount AND e.released_amount=0 AND a.allocated_amount=a.committed_amount AND a.released_amount=0 AND e.requested_amount=b.granted_amount AND a.allocated_amount=b.granted_amount AND b.granted_amount=p.credit_amount AND p.status IN ('SCHEDULED','GRANTED','USED') AND s.status IN ('ACTIVE','CANCEL_SCHEDULED','ENDED'))))
            ORDER BY CASE b.bucket_type WHEN 'BETA' THEN 1 WHEN 'PRO_PLAN' THEN 2 WHEN 'TOP_UP' THEN 3 ELSE 4 END,
                     b.expires_at ASC NULLS LAST,b.granted_at ASC,b.bucket_id ASC
            """, nativeQuery = true)
    List<CreditBucket> findSpendable(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Query(value = """
            SELECT b.* FROM credit_buckets b WHERE b.user_id=:userId AND b.available_amount>0 AND b.refund_held_amount=0
            AND (b.expires_at IS NULL OR b.expires_at>:now) AND (b.bucket_type IN ('BETA','TOP_UP') OR (b.bucket_type='PRO_PLAN' AND 1=(SELECT count(*) FROM credit_events e JOIN credit_allocations a ON a.credit_event_id=e.event_id JOIN subscription_periods p ON p.subscription_period_id=e.reference_id JOIN subscriptions s ON s.subscription_id=p.subscription_id WHERE a.credit_bucket_id=b.bucket_id AND e.user_id=b.user_id AND a.user_id=b.user_id AND p.user_id=b.user_id AND s.user_id=b.user_id AND e.event_type='GRANT' AND e.status='SETTLED' AND e.settlement_reason='SUCCESS' AND e.idempotency_key=b.grant_key AND b.grant_key='plan:v1:'||p.subscription_id||':'||p.period_index AND e.requested_amount=e.committed_amount AND e.released_amount=0 AND a.allocated_amount=a.committed_amount AND a.released_amount=0 AND e.requested_amount=b.granted_amount AND a.allocated_amount=b.granted_amount AND b.granted_amount=p.credit_amount AND p.status IN ('SCHEDULED','GRANTED','USED') AND s.status IN ('ACTIVE','CANCEL_SCHEDULED','ENDED'))))
            ORDER BY CASE b.bucket_type WHEN 'BETA' THEN 1 WHEN 'PRO_PLAN' THEN 2 WHEN 'TOP_UP' THEN 3 ELSE 4 END,
                     b.expires_at ASC NULLS LAST,b.granted_at ASC,b.bucket_id ASC FOR UPDATE OF b
            """, nativeQuery = true)
    List<CreditBucket> findSpendableForUpdate(@Param("userId") UUID userId, @Param("now") LocalDateTime now);
}
