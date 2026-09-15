package com.java.bukae.user.entity.plan;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PlanOperationTest {
    @Test
    void failedOperationCannotBeRevivedByLateSuccess() {
        PlanOperation operation = operation();
        LocalDateTime failedAt = LocalDateTime.parse("2026-09-15T12:01:00");

        operation.fail(failedAt);
        operation.succeed(failedAt.plusMinutes(1));

        assertThat(operation.getStatus()).isEqualTo(PlanOperationStatus.FAILED);
        assertThat(operation.getCompletedAt()).isEqualTo(failedAt);
    }

    @Test
    void terminalCallbacksAreIdempotent() {
        PlanOperation succeeded = operation();
        LocalDateTime completedAt = LocalDateTime.parse("2026-09-15T12:01:00");
        succeeded.succeed(completedAt);

        succeeded.succeed(completedAt.plusMinutes(1));
        succeeded.fail(completedAt.plusMinutes(2));

        assertThat(succeeded.getStatus()).isEqualTo(PlanOperationStatus.SUCCEEDED);
        assertThat(succeeded.getCompletedAt()).isEqualTo(completedAt);
    }

    private PlanOperation operation() {
        return PlanOperation.builder()
                .operationId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .operationType(PlanOperationType.REFERENCE_ANALYSIS)
                .resourceType(PlanResourceType.REFERENCE_ANALYSIS)
                .resourceId(UUID.randomUUID())
                .status(PlanOperationStatus.IN_FLIGHT)
                .accessBasis(PlanAccessBasis.BETA)
                .admittedAt(LocalDateTime.parse("2026-09-15T12:00:00"))
                .build();
    }
}
