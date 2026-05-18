package com.java.bukae.observability.repository;

import com.java.bukae.observability.entity.ProductEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface ProductEventRepository extends JpaRepository<ProductEvent, UUID> {

    interface EventCount {
        String getLabel();

        long getCount();
    }

    @Query("""
            select event.eventName as label, count(event) as count
            from ProductEvent event
            where event.occurredAt >= :since
            group by event.eventName
            """)
    List<EventCount> countByEventNameSince(LocalDateTime since);

    @Query("""
            select case
                       when event.workflowStep is null or trim(event.workflowStep) = '' then 'UNKNOWN'
                       else event.workflowStep
                   end as label,
                   count(event) as count
            from ProductEvent event
            where event.occurredAt >= :since
            group by case
                         when event.workflowStep is null or trim(event.workflowStep) = '' then 'UNKNOWN'
                         else event.workflowStep
                     end
            """)
    List<EventCount> countByWorkflowStepSince(LocalDateTime since);

    @Query("""
            select case
                       when event.category is null or trim(event.category) = '' then 'UNKNOWN'
                       else event.category
                   end as label,
                   count(event) as count
            from ProductEvent event
            where event.occurredAt >= :since
            group by case
                         when event.category is null or trim(event.category) = '' then 'UNKNOWN'
                         else event.category
                     end
            """)
    List<EventCount> countByCategorySince(LocalDateTime since);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ProductEvent event where event.occurredAt < :cutoff")
    int deleteAllOccurredBefore(LocalDateTime cutoff);
}
