package com.java.bukae.agent.service;

import com.java.bukae.agent.dto.response.AgentAcceptanceSummaryResponse;
import com.java.bukae.agent.entity.AgentEvalCase;
import com.java.bukae.agent.entity.AgentEvalResult;
import com.java.bukae.agent.entity.AgentHumanApproval;
import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.repository.AgentEvalCaseRepository;
import com.java.bukae.agent.repository.AgentEvalResultRepository;
import com.java.bukae.agent.repository.AgentHumanApprovalRepository;
import com.java.bukae.agent.repository.AgentRunRepository;
import com.java.bukae.agent.repository.AgentWorkflowStateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentAcceptanceMetricsService {

    private static final MetricTarget TERMINAL_CONVERGENCE_TARGET =
            new MetricTarget("terminal_convergence", "Terminal convergence", 99.9, "GTE", "pct");
    private static final MetricTarget REPEAT_QUESTION_TARGET =
            new MetricTarget("repeat_question_rate", "Repeat question rate", 3.0, "LTE", "pct");
    private static final MetricTarget MEDIAN_TURNS_TARGET =
            new MetricTarget("median_turns", "Median turns", 5.0, "LTE", "turns");
    private static final MetricTarget CLAIM_SAFETY_FAIL_TARGET =
            new MetricTarget("critical_claim_safety_fail_count", "Critical claim safety fail", 0.0, "LTE", "count");

    private final AgentRunRepository agentRunRepository;
    private final AgentHumanApprovalRepository agentHumanApprovalRepository;
    private final AgentWorkflowStateRepository agentWorkflowStateRepository;
    private final AgentEvalCaseRepository agentEvalCaseRepository;
    private final AgentEvalResultRepository agentEvalResultRepository;

    @Transactional(readOnly = true)
    public AgentAcceptanceSummaryResponse getCurrentSummary() {
        List<AgentRun> runs = agentRunRepository.findAll();
        List<AgentHumanApproval> approvals = agentHumanApprovalRepository.findAll();
        List<AgentWorkflowState> workflowStates = agentWorkflowStateRepository.findAll();

        long totalRuns = runs.size();
        long terminalRuns = runs.stream().filter(this::isTerminalRun).count();
        double terminalConvergenceRate = percentage(terminalRuns, totalRuns, 100.0);

        List<AgentRun> recoveryRuns = runs.stream()
                .filter(run -> run.getRecoveryAttempts() > 0)
                .toList();
        long successfulRecoveryRuns = recoveryRuns.stream()
                .filter(this::isSuccessfulTerminalRun)
                .count();
        long recoveryExhaustedCount = recoveryRuns.stream()
                .filter(run -> isFailedTerminalRun(run) && run.getRecoveryAttempts() > 0)
                .count();
        double recoverySuccessRate = percentage(successfulRecoveryRuns, recoveryRuns.size(), 100.0);

        Map<String, Long> approvalCountsByKey = approvals.stream()
                .collect(Collectors.groupingBy(
                        approval -> approval.getJobId() + ":" + approval.getApprovalType(),
                        Collectors.counting()
                ));
        long repeatedQuestionCount = approvalCountsByKey.values().stream()
                .mapToLong(count -> Math.max(0L, count - 1L))
                .sum();
        double repeatQuestionRate = percentage(repeatedQuestionCount, approvals.size(), 0.0);

        Map<UUID, Long> turnsByJob = approvals.stream()
                .collect(Collectors.groupingBy(AgentHumanApproval::getJobId, Collectors.counting()));
        double medianTurns = calculateMedian(turnsByJob.values());

        long criticalClaimSafetyFailCount = workflowStates.stream()
                .filter(this::hasCriticalClaimSafetyFail)
                .count();

        Map<String, Object> checks = new HashMap<>();
        checks.put(TERMINAL_CONVERGENCE_TARGET.metricName(), buildCheck(terminalConvergenceRate, TERMINAL_CONVERGENCE_TARGET));
        checks.put(REPEAT_QUESTION_TARGET.metricName(), buildCheck(repeatQuestionRate, REPEAT_QUESTION_TARGET));
        checks.put(MEDIAN_TURNS_TARGET.metricName(), buildCheck(medianTurns, MEDIAN_TURNS_TARGET));
        checks.put(CLAIM_SAFETY_FAIL_TARGET.metricName(), buildCheck(criticalClaimSafetyFailCount, CLAIM_SAFETY_FAIL_TARGET));

        return AgentAcceptanceSummaryResponse.builder()
                .generatedAt(LocalDateTime.now())
                .totalRuns(totalRuns)
                .terminalRuns(terminalRuns)
                .terminalConvergenceRate(terminalConvergenceRate)
                .recoveryRunCount(recoveryRuns.size())
                .successfulRecoveryRuns(successfulRecoveryRuns)
                .recoverySuccessRate(recoverySuccessRate)
                .recoveryExhaustedCount(recoveryExhaustedCount)
                .approvalCount(approvals.size())
                .repeatedQuestionCount(repeatedQuestionCount)
                .repeatQuestionRate(repeatQuestionRate)
                .medianTurns(medianTurns)
                .criticalClaimSafetyFailCount(criticalClaimSafetyFailCount)
                .checks(checks)
                .build();
    }

    @Transactional
    public List<AgentEvalResult> recordCurrentSnapshot() {
        AgentAcceptanceSummaryResponse summary = getCurrentSummary();
        Map<String, AgentEvalCase> evalCases = ensureDefaultCases().stream()
                .collect(Collectors.toMap(AgentEvalCase::getCaseKey, Function.identity()));

        List<AgentEvalResult> results = List.of(
                buildEvalResult(summary, evalCases.get(TERMINAL_CONVERGENCE_TARGET.metricName()), TERMINAL_CONVERGENCE_TARGET,
                        summary.getTerminalConvergenceRate(), summary.getTotalRuns()),
                buildEvalResult(summary, evalCases.get(REPEAT_QUESTION_TARGET.metricName()), REPEAT_QUESTION_TARGET,
                        summary.getRepeatQuestionRate(), summary.getApprovalCount()),
                buildEvalResult(summary, evalCases.get(MEDIAN_TURNS_TARGET.metricName()), MEDIAN_TURNS_TARGET,
                        summary.getMedianTurns(), summary.getApprovalCount()),
                buildEvalResult(summary, evalCases.get(CLAIM_SAFETY_FAIL_TARGET.metricName()), CLAIM_SAFETY_FAIL_TARGET,
                        summary.getCriticalClaimSafetyFailCount(), summary.getTotalRuns())
        );

        return agentEvalResultRepository.saveAll(results);
    }

    private List<AgentEvalCase> ensureDefaultCases() {
        Map<String, MetricTarget> targets = Map.of(
                TERMINAL_CONVERGENCE_TARGET.metricName(), TERMINAL_CONVERGENCE_TARGET,
                REPEAT_QUESTION_TARGET.metricName(), REPEAT_QUESTION_TARGET,
                MEDIAN_TURNS_TARGET.metricName(), MEDIAN_TURNS_TARGET,
                CLAIM_SAFETY_FAIL_TARGET.metricName(), CLAIM_SAFETY_FAIL_TARGET
        );

        Map<String, AgentEvalCase> existing = agentEvalCaseRepository.findByCaseKeyIn(targets.keySet()).stream()
                .collect(Collectors.toMap(AgentEvalCase::getCaseKey, Function.identity()));

        List<AgentEvalCase> missingCases = new ArrayList<>();
        for (MetricTarget target : targets.values()) {
            if (!existing.containsKey(target.metricName())) {
                missingCases.add(AgentEvalCase.acceptance(
                        target.metricName(),
                        target.title(),
                        target.metricName(),
                        target.thresholdValue(),
                        target.comparisonOperator(),
                        "RabbitMQ-only workflow acceptance metric"
                ));
            }
        }

        if (!missingCases.isEmpty()) {
            List<AgentEvalCase> savedCases = agentEvalCaseRepository.saveAll(missingCases);
            existing.putAll(savedCases.stream().collect(Collectors.toMap(AgentEvalCase::getCaseKey, Function.identity())));
        }

        return new ArrayList<>(existing.values());
    }

    private AgentEvalResult buildEvalResult(
            AgentAcceptanceSummaryResponse summary,
            AgentEvalCase evalCase,
            MetricTarget target,
            double actualValue,
            long sampleSize
    ) {
        return AgentEvalResult.record(
                evalCase,
                target.metricName(),
                actualValue,
                target.metricUnit(),
                isPassed(actualValue, target),
                sampleSize,
                Map.of(
                        "generated_at", summary.getGeneratedAt().toString(),
                        "threshold", target.thresholdValue(),
                        "comparison_operator", target.comparisonOperator()
                )
        );
    }

    private Map<String, Object> buildCheck(double actualValue, MetricTarget target) {
        return Map.of(
                "actual", round(actualValue),
                "target", target.thresholdValue(),
                "comparison_operator", target.comparisonOperator(),
                "passed", isPassed(actualValue, target)
        );
    }

    private boolean isPassed(double actualValue, MetricTarget target) {
        return switch (target.comparisonOperator()) {
            case "GTE" -> actualValue >= target.thresholdValue();
            case "LTE" -> actualValue <= target.thresholdValue();
            default -> false;
        };
    }

    private boolean isTerminalRun(AgentRun run) {
        String status = valueOrEmpty(run.getStatus());
        String terminalStatus = valueOrEmpty(run.getTerminalStatus());
        return "COMPLETED".equals(status)
                || "FAILED".equals(status)
                || "RELEASED".equals(status)
                || "COMPLETED".equals(terminalStatus)
                || "FAILED".equals(terminalStatus);
    }

    private boolean isSuccessfulTerminalRun(AgentRun run) {
        String status = valueOrEmpty(run.getStatus());
        String terminalStatus = valueOrEmpty(run.getTerminalStatus());
        return "COMPLETED".equals(status)
                || "COMPLETED".equals(terminalStatus)
                || ("RELEASED".equals(status) && !"FAILED".equals(terminalStatus));
    }

    private boolean isFailedTerminalRun(AgentRun run) {
        String status = valueOrEmpty(run.getStatus());
        String terminalStatus = valueOrEmpty(run.getTerminalStatus());
        return "FAILED".equals(status) || "FAILED".equals(terminalStatus);
    }

    @SuppressWarnings("unchecked")
    private boolean hasCriticalClaimSafetyFail(AgentWorkflowState workflowState) {
        Map<String, Object> snapshot = workflowState.getSnapshotData();
        if (snapshot == null || snapshot.isEmpty()) {
            return false;
        }

        Object rawClaimSafetyReport = snapshot.get("claimSafetyReport");
        if (rawClaimSafetyReport instanceof Map<?, ?> reportMap) {
            Object status = ((Map<String, Object>) reportMap).get("status");
            if ("blocked".equalsIgnoreCase(valueOrEmpty(status))) {
                return true;
            }
        }

        Object rawReviewReports = snapshot.get("reviewReports");
        if (rawReviewReports instanceof Collection<?> reports) {
            for (Object rawReport : reports) {
                if (!(rawReport instanceof Map<?, ?> reportMap)) {
                    continue;
                }
                Map<String, Object> report = (Map<String, Object>) reportMap;
                if ("claim_safety".equalsIgnoreCase(valueOrEmpty(report.get("review_type")))
                        && "blocked".equalsIgnoreCase(valueOrEmpty(report.get("status")))) {
                    return true;
                }
            }
        }

        return false;
    }

    private double percentage(long numerator, long denominator, double emptyFallback) {
        if (denominator <= 0) {
            return emptyFallback;
        }
        return round(((double) numerator / (double) denominator) * 100.0);
    }

    private double calculateMedian(Collection<Long> values) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Long> sorted = values.stream()
                .sorted(Comparator.naturalOrder())
                .toList();
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return round((sorted.get(middle - 1) + sorted.get(middle)) / 2.0);
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private String valueOrEmpty(Object value) {
        return value == null ? "" : value.toString().trim().toUpperCase();
    }

    private record MetricTarget(
            String metricName,
            String title,
            double thresholdValue,
            String comparisonOperator,
            String metricUnit
    ) {
    }
}
