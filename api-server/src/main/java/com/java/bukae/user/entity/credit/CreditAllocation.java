package com.java.bukae.user.entity.credit;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Check;

import java.util.UUID;

@Entity @Getter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "credit_allocations",
        uniqueConstraints = @UniqueConstraint(name = "uk_credit_allocations_event_bucket", columnNames = {"credit_event_id", "credit_bucket_id"}),
        indexes = @Index(name = "idx_credit_allocations_bucket", columnList = "credit_bucket_id"))
@Check(constraints = "allocated_amount > 0 and committed_amount >= 0 and released_amount >= 0 and committed_amount + released_amount <= allocated_amount")
public class CreditAllocation extends BaseTimeEntity {
    @Id @Column(name = "allocation_id", nullable = false, columnDefinition = "uuid") @NonNull private UUID allocationId;
    @Column(name = "user_id", nullable = false, columnDefinition = "uuid") @NonNull private UUID userId;
    @Column(name = "credit_event_id", nullable = false, columnDefinition = "uuid") @NonNull private UUID creditEventId;
    @Column(name = "credit_bucket_id", nullable = false, columnDefinition = "uuid") @NonNull private UUID creditBucketId;
    @Column(name = "allocated_amount", nullable = false) @NonNull private Long allocatedAmount;
    @Column(name = "committed_amount", nullable = false) @Builder.Default @NonNull private Long committedAmount = 0L;
    @Column(name = "released_amount", nullable = false) @Builder.Default @NonNull private Long releasedAmount = 0L;
    @Version @Column(name = "version", nullable = false) @Builder.Default private Long version = 0L;

    public void settle(long committed, long released) {
        if (committed < 0 || released < 0 || committed + released != allocatedAmount) throw new IllegalArgumentException("할당 전체를 정산해야 합니다.");
        committedAmount = committed; releasedAmount = released;
    }
}
