package com.java.bukae.user.entity.plan;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "plan_resource_grants", uniqueConstraints =
        @UniqueConstraint(name = "uk_plan_resource_grants_resource", columnNames = {"user_id", "resource_type", "resource_id"}),
        indexes = @Index(name = "idx_plan_resource_grants_subscription", columnList = "source_subscription_id"))
@Check(constraints = "(source_subscription_id is not null) <> (source_gift_grant_id is not null)")
public class PlanResourceGrant extends BaseTimeEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "plan_resource_grant_id", nullable = false, columnDefinition = "uuid")
    private UUID planResourceGrantId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type", nullable = false, length = 30)
    private PlanResourceType resourceType;

    @Column(name = "resource_id", nullable = false, columnDefinition = "uuid")
    private UUID resourceId;

    @Column(name = "source_subscription_id", columnDefinition = "uuid")
    private UUID sourceSubscriptionId;

    @Column(name = "source_gift_grant_id", columnDefinition = "uuid")
    private UUID sourceGiftGrantId;

    @Column(name = "granted_at", nullable = false)
    private LocalDateTime grantedAt;
}
