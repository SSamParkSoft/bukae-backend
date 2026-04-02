package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoopTemporalWorkflowGatewayTest {

    private final NoopTemporalWorkflowGateway gateway = new NoopTemporalWorkflowGateway();

    @Test
    @DisplayName("Temporal 비활성화 상태에서 project workflow 시작 요청은 설정 오류로 즉시 실패해야 한다")
    void startProjectWorkflow_shouldFailFast() {
        UUID projectId = UUID.randomUUID();

        assertThatThrownBy(() -> gateway.startProjectWorkflow(
                new ProjectWorkflowStartRequest(projectId, UUID.randomUUID(), "테스트", "memo", "qa")
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SERVER_CONFIG_ERROR);
    }

    @Test
    @DisplayName("Temporal 비활성화 상태에서 generation signal도 설정 오류로 즉시 실패해야 한다")
    void requestGeneration_shouldFailFast() {
        UUID projectId = UUID.randomUUID();

        assertThatThrownBy(() -> gateway.requestGeneration(
                new ProjectWorkflowCreateGenerationSignal(projectId, UUID.randomUUID(), UUID.randomUUID(), "single", 1)
        ))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException businessException = (BusinessException) error;
                    assertThat(businessException.getErrorCode()).isEqualTo(ErrorCode.SERVER_CONFIG_ERROR);
                    assertThat(businessException.getMessage()).contains("APP_TEMPORAL_ENABLED=true");
                });
    }
}
