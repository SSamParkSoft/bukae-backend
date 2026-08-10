package com.java.bukae.project.service;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.workflow.reference.ReferenceDispatchFailure;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Fail-closed replay predicate. It deliberately has no mutation or operator
 * endpoint: durable audit/schema work is blocked while SQL changes are out of
 * scope, so callers must treat false as a review-required outcome.
 */
@Component
public class ReferenceAnalysisReplayGuard {

    public Eligibility evaluate(
            ReferenceAnalysisDispatch dispatch,
            ReferenceAnalysis analysis,
            Optional<Boolean> workflowExecutionExists
    ) {
        if (dispatch == null || analysis == null || workflowExecutionExists.isEmpty()) {
            return Eligibility.rejected("REPLAY_REQUIRES_AUTHORITATIVE_WORKFLOW_LOOKUP");
        }
        if (workflowExecutionExists.get()) {
            return Eligibility.rejected("WORKFLOW_EXECUTION_ALREADY_EXISTS");
        }
        if (dispatch.getStatus() != com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus.DEAD_LETTERED
                || analysis.getStatus() != ReferenceAnalysisStatus.FAILED
                || analysis.getFailure() != com.java.bukae.project.entity.ReferenceFailure.INTERNAL) {
            return Eligibility.rejected("DOMAIN_STATE_NOT_REPLAYABLE");
        }
        if (dispatch.getLastRunId() != null
                || dispatch.getRequestHash() == null || dispatch.getRequestHash().isBlank()
                || dispatch.getWorkflowId() == null || dispatch.getWorkflowId().isBlank()
                || dispatch.getLastError() == null
                || !dispatch.getLastError().equals(
                "code=" + ReferenceDispatchFailure.Code.TEMPORAL_FRONTEND_UNAVAILABLE_PRE_ACCEPT.name())) {
            return Eligibility.rejected("PRE_ACCEPT_EVIDENCE_MISSING");
        }
        if (analysis.isCreditAuthorized() || analysis.getPersistenceAckId() != null) {
            return Eligibility.rejected("CREDIT_OR_PERSISTENCE_GUARD_FAILED");
        }
        return Eligibility.eligible();
    }

    public record Eligibility(boolean allowed, String reason) {
        static Eligibility eligible() {
            return new Eligibility(true, "ELIGIBLE");
        }

        static Eligibility rejected(String reason) {
            return new Eligibility(false, reason);
        }
    }
}
