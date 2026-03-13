package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.event.AgentInterviewAnswerSubmittedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentRecoverySweeper {

    private final AgentRunJournalService agentRunJournalService;
    private final AgentWorkflowStateService agentWorkflowStateService;
    private final AgentService agentService;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${agent.recovery.lease-ttl-seconds:60}")
    private int leaseTtlSeconds;

    @Value("${agent.recovery.max-attempts:3}")
    private int maxRecoveryAttempts;

    @Value("${agent.recovery.min-state-age-seconds:15}")
    private int minStateAgeSeconds;

    @Scheduled(fixedDelayString = "${agent.recovery.sweeper.fixed-delay-ms:30000}")
    @Transactional
    public void sweepStaleRuns() {
        List<AgentRun> staleRuns = agentRunJournalService.findStaleRuns(LocalDateTime.now());
        for (AgentRun staleRun : staleRuns) {
            recover(staleRun);
        }
    }

    private void recover(AgentRun staleRun) {
        AgentWorkflowState workflowState = agentWorkflowStateService.getByJobId(staleRun.getJobId());
        if (isTerminal(workflowState.getJobStatus())) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        if (workflowState.getUpdatedAt() != null
                && workflowState.getUpdatedAt().isAfter(now.minusSeconds(minStateAgeSeconds))) {
            agentRunJournalService.deferLease(staleRun.getRunId(), leaseTtlSeconds);
            log.debug("[AgentRecoverySweeper] 최근 상태 변경이 있어 recovery를 보류합니다. jobId={}, runId={}, updatedAt={}",
                    staleRun.getJobId(), staleRun.getRunId(), workflowState.getUpdatedAt());
            return;
        }

        if (workflowState.isInterviewPending() || "INTERVIEW_PENDING".equalsIgnoreCase(workflowState.getCurrentStage())) {
            agentRunJournalService.deferLease(staleRun.getRunId(), leaseTtlSeconds);
            log.debug("[AgentRecoverySweeper] 인터뷰 대기 run은 pause 상태를 유지합니다. jobId={}, runId={}",
                    staleRun.getJobId(), staleRun.getRunId());
            return;
        }

        int nextRecoveryAttempt = staleRun.getRecoveryAttempts() + 1;
        if (nextRecoveryAttempt > maxRecoveryAttempts) {
            agentRunJournalService.markRecoveryExhausted(staleRun.getRunId());
            agentService.markJobFailedFromDlq(staleRun.getJobId(), "Worker recovery attempts exhausted");
            log.warn("[AgentRecoverySweeper] 복구 횟수 초과로 FAILED 처리합니다. jobId={}, runId={}, attempts={}",
                    staleRun.getJobId(), staleRun.getRunId(), staleRun.getRecoveryAttempts());
            return;
        }

        AgentWorkflowStateService.RecoveryResumeCommand recoveryResume = agentWorkflowStateService.prepareRecoveryResume(
                staleRun.getJobId(),
                nextRecoveryAttempt
        );
        agentRunJournalService.markRecoveryRequested(
                staleRun.getRunId(),
                recoveryResume.commandVersion(),
                leaseTtlSeconds
        );

        eventPublisher.publishEvent(new AgentInterviewAnswerSubmittedEvent(
                recoveryResume.jobId(),
                null,
                recoveryResume.stateVersion(),
                recoveryResume.commandVersion(),
                recoveryResume.workflowVersion(),
                "recovery",
                recoveryResume.stateSnapshot()
        ));

        log.info("[AgentRecoverySweeper] stale run recovery를 발행했습니다. jobId={}, runId={}, commandVersion={}, attempt={}",
                staleRun.getJobId(), staleRun.getRunId(), recoveryResume.commandVersion(), nextRecoveryAttempt);
    }

    private boolean isTerminal(JobStatus status) {
        return status == JobStatus.COMPLETED || status == JobStatus.FAILED;
    }
}
