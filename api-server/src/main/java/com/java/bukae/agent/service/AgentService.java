package com.java.bukae.agent.service;

import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.dto.response.AgentJobResponse;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.AgentHumanApproval;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.event.AgentInterviewAnswerSubmittedEvent;
import com.java.bukae.agent.event.AgentJobCreatedEvent;
import com.java.bukae.agent.repository.AgentJobRepository;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    private static final List<String> INTERVIEW_RESUME_CONTEXT_KEYS = List.of(
            "currentQuestion",
            "currentQuestionId",
            "currentTargetSlots",
            "targetSlots",
            "currentInterviewMode",
            "conversationMode",
            "questionType",
            "pendingConfirmation",
            "isFinalConfirmDone",
            "interviewStrategyContext",
            "decisionCards",
            "openDecisions",
            "interviewTurnIndex",
            "approvedBrief",
            "briefReviewDone",
            "briefReviewFeedback",
            "finalConfirmNote",
            "claimSafetyReport",
            "traceLog"
    );

    private final AgentJobRepository agentJobRepository;
    private final AgentWorkflowStateService agentWorkflowStateService;
    private final AgentRunJournalService agentRunJournalService;
    private final AgentHumanApprovalService agentHumanApprovalService;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${agent.recovery.lease-ttl-seconds:60}")
    private int recoveryLeaseTtlSeconds = 60;

    /**
     * [1. 소싱 작업 생성 (Task 1.3)]
     * 프론트엔드로부터 요청을 받아 DB에 PENDING 상태로 저장하고 워커 큐로 전송합니다.
     */
    @Transactional
    public AgentJobResponse createAgentJob(UUID userId, AgentJobCreateRequest request) {
        log.info("[AgentService] 소싱 및 분석 Job 생성 요청 수신. UserID={}", userId);

        String normalizedVideoUrl = normalizeRequiredText(request.getVideoUrl());
        String normalizedProductInfoUrl = normalizeOptionalUrl(request.getProductInfoUrl());
        String normalizedProductInfoText = normalizeOptionalText(request.getProductInfoText());
        List<String> normalizedProductImageUrls = normalizeOptionalUrls(request.getProductImageUrls());

        // 1. 엔티티 생성 및 초기 상태 설정
        AgentJob newJob = AgentJob.builder()
                .userId(userId)
                .videoUrl(normalizedVideoUrl)
                .productInfoUrl(normalizedProductInfoUrl)
                .productInfoText(normalizedProductInfoText)
                .productImageUrls(normalizedProductImageUrls)
                .build();

        // 2. DB 영속성 보장 (이 시점에 UUID 채번 및 CreatedAt 생성됨)
        AgentJob savedJob = agentJobRepository.save(newJob);
        agentWorkflowStateService.initializeForJob(savedJob);

        // 3. DB 커밋 이후에만 MQ 발행하도록 도메인 이벤트 발행
        eventPublisher.publishEvent(new AgentJobCreatedEvent(savedJob));

        log.info("[AgentService] Job 생성 완료. JobID={}", savedJob.getId());

        var workflowStateOptional = agentWorkflowStateService.findByJobId(savedJob.getId());
        AgentWorkflowState workflowState = workflowStateOptional != null ? workflowStateOptional.orElse(null) : null;
        return AgentJobResponse.fromEntity(
                savedJob,
                workflowState,
                agentRunJournalService.findLatestByJobId(savedJob.getId()).orElse(null)
        );
    }

    /**
     * [Epic 4 - 랭그래프 유저 답변 액션 중계기]
     * 유저의 응답을 받아 상태를 다시 ANALYZING(런타임)으로 되돌리고, RabbitMQ로 발송합니다.
     */
    @Transactional
    public void submitInterviewAnswer(UUID jobId, UUID userId, AgentInterviewAnswerRequest request) {

        AgentJob job = findOwnedJobOrThrow(jobId, userId);

        // 유저 답변이 허용된 상태(WAITING_USER_INTERVIEW)인지 검증
        if (job.getStatus() != JobStatus.WAITING_USER_INTERVIEW) {
            log.warn("[AgentService] 허용되지 않은 상태에서 인터뷰 응답 수신 시도: {} (Current: {})", jobId, job.getStatus());
            throw new IllegalStateException("현재 유저의 답변을 기다리는 상태가 아닙니다.");
        }

        AgentWorkflowState workflowStateBeforeAnswer = agentWorkflowStateService.getByJobId(jobId);
        Map<String, Object> resumeContextSnapshot = copyInterviewResumeContext(workflowStateBeforeAnswer.getSnapshotData());

        // DB에 답변 누적 (원한다면 Append 로직을 짤 수 있으나, 현재 모델은 LangGraph가 State로 직접 추적함)
        // 일단 프론트엔드가 '분석중' 으로 표시하도록 상태 롤백
        job.updateStatus(JobStatus.ANALYZING);
        agentWorkflowStateService.recordInterviewAnswer(jobId, request.getAnswer());
        var workflowState = agentWorkflowStateService.getByJobId(jobId);
        Map<String, Object> eventSnapshot = workflowState.getSnapshotData() == null
                ? new HashMap<>()
                : new HashMap<>(workflowState.getSnapshotData());
        mergeInterviewResumeContext(eventSnapshot, resumeContextSnapshot);
        agentRunJournalService.resumeLatestRun(
                jobId,
                workflowState.getActiveCommandVersion(),
                workflowState.getStateVersion(),
                workflowState.getWorkflowVersion(),
                recoveryLeaseTtlSeconds
        );

        // 커밋 이후에만 인터뷰 메시지가 발행되도록 이벤트 발행
        eventPublisher.publishEvent(new AgentInterviewAnswerSubmittedEvent(
                job.getId(),
                request.getAnswer(),
                workflowState.getStateVersion(),
                workflowState.getActiveCommandVersion(),
                workflowState.getWorkflowVersion(),
                "user_answer",
                eventSnapshot
        ));

        log.info("[AgentService] 💬 유저 인터뷰 응답 RabbitMQ 발행 완료 - Job: {}, Answer(length): {}",
                jobId, request.getAnswer().length());
    }

    /**
     * [RabbitMQ Listener 전용] 파이프라인 진행 및 완료, 에러 시 상태 DB 업데이트
     */
    @Transactional
    public void updateJobResult(UUID jobId, JobStatus status, String errorMessage, String skeletonUrl, String guideUrl,
            String scriptUrl) {
        AgentJob job = agentJobRepository.findById(jobId)
                .orElse(null);

        if (job == null) {
            log.warn("[AgentService] DB 갱신 시도 중 알 수 없는 Job ID 발견: {}", jobId);
            return;
        }

        if (isTerminalStatus(job.getStatus())) {
            log.warn("[AgentService] 이미 종료된 Job 업데이트를 무시합니다. jobId={}, currentStatus={}, incomingStatus={}",
                    jobId, job.getStatus(), status);
            return;
        }

        // 상태가 null이 아니면 업데이트 (부분 업데이트 허용)
        if (status != null) {
            job.updateStatus(status);
        }

        if (status == JobStatus.FAILED && errorMessage != null) {
            job.setErrorMessage(errorMessage);
        }

        if (skeletonUrl != null || guideUrl != null || scriptUrl != null) {
            Map<String, Object> resultData = job.getResultData();
            if (resultData == null) {
                resultData = new HashMap<>();
            }

            if (skeletonUrl != null)
                resultData.put("skeletonUrl", skeletonUrl);
            if (guideUrl != null)
                resultData.put("guideUrl", guideUrl);
            if (scriptUrl != null)
                resultData.put("scriptUrl", scriptUrl);

            job.setResultData(resultData);
        }

        log.info("[AgentService] Job({}) 상태 갱신 됨: {}", jobId, status != null ? status : "ONLY_JSON_MERGED");
    }

    /**
     * [4. 단건 Job 상세 조회]
     * 프론트엔드에서 최종 산출물 링크를 안전하게 가져가기 위해 사용합니다.
     */
    @Transactional(readOnly = true)
    public AgentJobResponse getAgentJob(UUID jobId, UUID userId) {
        AgentJob job = findOwnedJobOrThrow(jobId, userId);
        var workflowStateOptional = agentWorkflowStateService.findByJobId(jobId);
        AgentWorkflowState workflowState = workflowStateOptional != null ? workflowStateOptional.orElse(null) : null;
        AgentJobResponse response = AgentJobResponse.fromEntity(
                job,
                workflowState,
                agentRunJournalService.findLatestByJobId(jobId).orElse(null)
        );

        if (response.getRunSummary() == null) {
            return response;
        }

        Map<String, Object> runSummary = new HashMap<>(response.getRunSummary());
        Object rawRunId = runSummary.get("run_id");
        if (rawRunId != null) {
            runSummary.putAll(agentRunJournalService.buildNodeSummary(UUID.fromString(rawRunId.toString())));
        }

        AgentHumanApproval latestPendingApproval = agentHumanApprovalService.findLatestPendingByJobId(jobId).orElse(null);
        if (latestPendingApproval != null) {
            runSummary.put("pending_approval", Map.of(
                    "approval_type", latestPendingApproval.getApprovalType(),
                    "required", latestPendingApproval.isRequired(),
                    "status", latestPendingApproval.getStatus(),
                    "reason", latestPendingApproval.getReason()
            ));
        }

        return AgentJobResponse.builder()
                .jobId(response.getJobId())
                .status(response.getStatus())
                .createdAt(response.getCreatedAt())
                .resultData(response.getResultData())
                .runSummary(runSummary)
                .latestReview(response.getLatestReview())
                .factGraphSummary(response.getFactGraphSummary())
                .benchmarkBreakdownUrl(response.getBenchmarkBreakdownUrl())
                .build();
    }

    @Transactional(readOnly = true)
    public void validateJobOwnership(UUID jobId, UUID userId) {
        findOwnedJobOrThrow(jobId, userId);
    }

    @Transactional(readOnly = true)
    public boolean shouldProcessStatusMessage(UUID jobId, String stage) {
        AgentJob job = agentJobRepository.findById(jobId)
                .orElse(null);

        if (job == null) {
            log.warn("[AgentService] 상태 메시지를 무시합니다. 알 수 없는 Job ID: {}, stage={}", jobId, stage);
            return false;
        }

        if (isTerminalStatus(job.getStatus())) {
            log.warn("[AgentService] 종료된 Job의 지연 상태 메시지를 무시합니다. jobId={}, currentStatus={}, stage={}",
                    jobId, job.getStatus(), stage);
            return false;
        }

        return true;
    }

    @Transactional
    public boolean markJobFailedFromDlq(UUID jobId, String errorMessage) {
        AgentJob job = agentJobRepository.findById(jobId)
                .orElse(null);

        if (job == null) {
            log.warn("[AgentService] DLQ 실패 마감 불가 - 알 수 없는 Job ID: {}", jobId);
            return false;
        }

        if (isTerminalStatus(job.getStatus())) {
            log.warn("[AgentService] DLQ 실패 마감 생략 - 이미 종료된 Job: jobId={}, currentStatus={}",
                    jobId, job.getStatus());
            return false;
        }

        job.fail(errorMessage);
        agentWorkflowStateService.recordFailure(jobId, "DLQ_FAILED", errorMessage);
        log.error("[AgentService] DLQ 유입으로 Job을 FAILED 처리합니다. jobId={}, reason={}", jobId, errorMessage);
        return true;
    }

    private AgentJob findOwnedJobOrThrow(UUID jobId, UUID userId) {
        AgentJob job = agentJobRepository.findById(jobId)
                .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));

        if (!job.getUserId().equals(userId)) {
            log.warn("[AgentService] 권한 없는 Job 접근 시도. jobId={}, requester={}, owner={}",
                    jobId, userId, job.getUserId());
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        return job;
    }

    private boolean isTerminalStatus(JobStatus status) {
        return status == JobStatus.COMPLETED || status == JobStatus.FAILED;
    }

    private Map<String, Object> copyInterviewResumeContext(Map<String, Object> snapshotData) {
        if (snapshotData == null || snapshotData.isEmpty()) {
            return Map.of();
        }

        Map<String, Object> resumeContext = new HashMap<>();
        for (String key : INTERVIEW_RESUME_CONTEXT_KEYS) {
            copyIfPresent(snapshotData, resumeContext, key);
        }
        return resumeContext;
    }

    private void mergeInterviewResumeContext(Map<String, Object> baseSnapshot, Map<String, Object> resumeContextSnapshot) {
        if (resumeContextSnapshot == null || resumeContextSnapshot.isEmpty()) {
            return;
        }

        for (String key : INTERVIEW_RESUME_CONTEXT_KEYS) {
            if ("currentTargetSlots".equals(key) || "targetSlots".equals(key)) {
                Object rawTargetSlots = resumeContextSnapshot.get(key);
                if (rawTargetSlots instanceof List<?> targetSlots) {
                    baseSnapshot.put(key, targetSlots);
                }
                continue;
            }
            copyIfPresent(resumeContextSnapshot, baseSnapshot, key);
        }
    }

    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key) && source.get(key) != null) {
            target.put(key, source.get(key));
        }
    }

    private String normalizeRequiredText(String value) {
        return value == null ? null : value.trim();
    }

    private String normalizeOptionalText(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isBlank() ? null : normalized;
    }

    private String normalizeOptionalUrl(String value) {
        String normalized = normalizeOptionalText(value);
        if (normalized == null) {
            return null;
        }
        if (normalized.startsWith("www.")) {
            normalized = "https://" + normalized;
        }
        try {
            URI uri = new URI(normalized);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return normalized;
            }
            String scheme = uri.getScheme().toLowerCase();
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return normalized;
            }
            return uri.toString();
        } catch (URISyntaxException e) {
            return normalized;
        }
    }

    private List<String> normalizeOptionalUrls(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return null;
        }
        List<String> normalized = urls.stream()
                .map(this::normalizeOptionalUrl)
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .collect(Collectors.toList());
        return normalized.isEmpty() ? null : normalized;
    }
}
