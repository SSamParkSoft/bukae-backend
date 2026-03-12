package com.java.bukae.agent.service;

import com.java.bukae.agent.dto.response.AgentAcceptanceSummaryResponse;
import com.java.bukae.agent.entity.AgentEvalCase;
import com.java.bukae.agent.entity.AgentEvalResult;
import com.java.bukae.agent.entity.AgentHumanApproval;
import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.repository.AgentEvalCaseRepository;
import com.java.bukae.agent.repository.AgentEvalResultRepository;
import com.java.bukae.agent.repository.AgentHumanApprovalRepository;
import com.java.bukae.agent.repository.AgentRunRepository;
import com.java.bukae.agent.repository.AgentWorkflowStateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentAcceptanceMetricsServiceTest {

    @Mock
    private AgentRunRepository agentRunRepository;

    @Mock
    private AgentHumanApprovalRepository agentHumanApprovalRepository;

    @Mock
    private AgentWorkflowStateRepository agentWorkflowStateRepository;

    @Mock
    private AgentEvalCaseRepository agentEvalCaseRepository;

    @Mock
    private AgentEvalResultRepository agentEvalResultRepository;

    @InjectMocks
    private AgentAcceptanceMetricsService agentAcceptanceMetricsService;

    @Test
    @DisplayName("acceptance summary는 run/approval/workflow 상태를 기반으로 지표를 계산해야 한다")
    void getCurrentSummary_shouldAggregateMetrics() {
        UUID job1 = UUID.randomUUID();
        UUID job2 = UUID.randomUUID();
        UUID job3 = UUID.randomUUID();

        AgentRun completedRun = AgentRun.builder()
                .runId(UUID.randomUUID())
                .jobId(job1)
                .status("COMPLETED")
                .terminalStatus("COMPLETED")
                .recoveryAttempts(1)
                .build();
        AgentRun failedRun = AgentRun.builder()
                .runId(UUID.randomUUID())
                .jobId(job2)
                .status("FAILED")
                .terminalStatus("FAILED")
                .recoveryAttempts(2)
                .build();
        AgentRun runningRun = AgentRun.builder()
                .runId(UUID.randomUUID())
                .jobId(job3)
                .status("RUNNING")
                .recoveryAttempts(0)
                .build();

        given(agentRunRepository.findAll()).willReturn(List.of(completedRun, failedRun, runningRun));
        given(agentHumanApprovalRepository.findAll()).willReturn(List.of(
                AgentHumanApproval.required(UUID.randomUUID(), job1, "slot_collection.product_name", "first"),
                AgentHumanApproval.required(UUID.randomUUID(), job1, "slot_collection.product_name", "duplicate"),
                AgentHumanApproval.required(UUID.randomUUID(), job2, "brief_review_confirmation", "second job")
        ));
        given(agentWorkflowStateRepository.findAll()).willReturn(List.of(
                AgentWorkflowState.builder()
                        .jobId(job1)
                        .jobStatus(JobStatus.ANALYZING)
                        .currentStage("ANALYZING")
                        .snapshotData(Map.of(
                                "claimSafetyReport", Map.of("status", "blocked")
                        ))
                        .build(),
                AgentWorkflowState.builder()
                        .jobId(job2)
                        .jobStatus(JobStatus.COMPLETED)
                        .currentStage("COMPLETED")
                        .snapshotData(Map.of(
                                "reviewReports", List.of(Map.of("review_type", "claim_safety", "status", "ok"))
                        ))
                        .build()
        ));

        AgentAcceptanceSummaryResponse summary = agentAcceptanceMetricsService.getCurrentSummary();

        assertThat(summary.getTotalRuns()).isEqualTo(3);
        assertThat(summary.getTerminalRuns()).isEqualTo(2);
        assertThat(summary.getTerminalConvergenceRate()).isEqualTo(66.67);
        assertThat(summary.getRecoveryRunCount()).isEqualTo(2);
        assertThat(summary.getSuccessfulRecoveryRuns()).isEqualTo(1);
        assertThat(summary.getRecoverySuccessRate()).isEqualTo(50.0);
        assertThat(summary.getRecoveryExhaustedCount()).isEqualTo(1);
        assertThat(summary.getApprovalCount()).isEqualTo(3);
        assertThat(summary.getRepeatedQuestionCount()).isEqualTo(1);
        assertThat(summary.getRepeatQuestionRate()).isEqualTo(33.33);
        assertThat(summary.getMedianTurns()).isEqualTo(1.5);
        assertThat(summary.getCriticalClaimSafetyFailCount()).isEqualTo(1);
        assertThat(summary.getChecks()).containsKeys(
                "terminal_convergence",
                "repeat_question_rate",
                "median_turns",
                "critical_claim_safety_fail_count"
        );
    }

    @Test
    @DisplayName("acceptance snapshot 저장은 기본 eval case를 seed하고 결과를 기록해야 한다")
    void recordCurrentSnapshot_shouldSeedCasesAndPersistResults() {
        given(agentRunRepository.findAll()).willReturn(List.of(
                AgentRun.builder()
                        .runId(UUID.randomUUID())
                        .jobId(UUID.randomUUID())
                        .status("COMPLETED")
                        .terminalStatus("COMPLETED")
                        .build()
        ));
        given(agentHumanApprovalRepository.findAll()).willReturn(List.of());
        given(agentWorkflowStateRepository.findAll()).willReturn(List.of());
        given(agentEvalCaseRepository.findByCaseKeyIn(anyCollection())).willReturn(List.of());
        given(agentEvalCaseRepository.saveAll(anyList())).willAnswer(invocation -> {
            List<AgentEvalCase> cases = invocation.getArgument(0);
            return List.of(
                    withId(cases, "terminal_convergence", 1L),
                    withId(cases, "repeat_question_rate", 2L),
                    withId(cases, "median_turns", 3L),
                    withId(cases, "critical_claim_safety_fail_count", 4L)
            );
        });
        given(agentEvalResultRepository.saveAll(anyList())).willAnswer(invocation -> invocation.getArgument(0));

        List<AgentEvalResult> results = agentAcceptanceMetricsService.recordCurrentSnapshot();

        assertThat(results).hasSize(4);
        assertThat(results)
                .extracting(AgentEvalResult::getMetricName)
                .containsExactlyInAnyOrder(
                        "terminal_convergence",
                        "repeat_question_rate",
                        "median_turns",
                        "critical_claim_safety_fail_count"
                );
        assertThat(results).allMatch(result -> result.getCaseId() != null);

        ArgumentCaptor<List<AgentEvalResult>> captor = ArgumentCaptor.forClass(List.class);
        verify(agentEvalResultRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(4);
    }

    private AgentEvalCase withId(List<AgentEvalCase> cases, String caseKey, Long id) {
        AgentEvalCase source = cases.stream()
                .filter(evalCase -> caseKey.equals(evalCase.getCaseKey()))
                .findFirst()
                .orElseThrow();
        return AgentEvalCase.builder()
                .id(id)
                .caseKey(source.getCaseKey())
                .title(source.getTitle())
                .targetMetric(source.getTargetMetric())
                .thresholdValue(source.getThresholdValue())
                .comparisonOperator(source.getComparisonOperator())
                .active(source.isActive())
                .notes(source.getNotes())
                .build();
    }
}
