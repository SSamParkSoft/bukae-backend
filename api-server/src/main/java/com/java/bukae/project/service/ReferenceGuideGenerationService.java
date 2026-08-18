package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.ReferenceGuideGenerationRequest;
import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.dto.response.GeneratedArtifactResponse;
import com.java.bukae.project.dto.response.ReferenceGuideGenerationResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.HistoryVisibility;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperation;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceGuideGenerationOperationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.ProjectWorkflowStartedEvent;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditTier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReferenceGuideGenerationService {

    public static final String OUTPUT_PROFILE = "SHOOTING_GUIDE_SCRIPT_V1";

    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final ReferenceGuideGenerationOperationRepository operationRepository;
    private final ProjectRepository projectRepository;
    private final BriefVersionRepository briefVersionRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final GenerationViewRepository generationViewRepository;
    private final ReferenceGuideTemplateAssembler templateAssembler;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final TemporalWorkflowProperties temporalWorkflowProperties;
    private final CreditService creditService;
    private final CreditCostPolicy creditCostPolicy;
    private final AccountLifecycleFence lifecycleFence;
    private final ObjectMapper objectMapper;

    @Transactional
    public ReferenceGuideGenerationResponse begin(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceGuideGenerationRequest request,
            String idempotencyKey
    ) {
        lifecycleFence.lockActive(userId);
        String key = requireKey(idempotencyKey);
        if (request == null || !OUTPUT_PROFILE.equals(request.outputProfile())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                    "outputProfile은 SHOOTING_GUIDE_SCRIPT_V1만 지원합니다.");
        }
        String requestHash = requestHash(userId, referenceAnalysisId, request.outputProfile(), key);
        ReferenceGuideGenerationOperation existing = operationRepository
                .findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            if (!Objects.equals(existing.getRequestHash(), requestHash)
                    || !Objects.equals(existing.getReferenceAnalysisId(), referenceAnalysisId)) {
                throw new BusinessException(ErrorCode.GENERATION_IDEMPOTENCY_KEY_REUSED);
            }
            return toResponse(existing);
        }

        ReferenceAnalysis referenceAnalysis = referenceAnalysisRepository
                .findByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "reference analysis를 찾을 수 없습니다."));
        if (referenceAnalysis.getStatus() != ReferenceAnalysisStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                    "완료된 reference analysis만 guide generation을 시작할 수 있습니다.");
        }
        requireV2Compatible(referenceAnalysis);
        Map<String, Object> referenceTemplate = templateAssembler.assemble(
                referenceAnalysisId, referenceAnalysis);

        Project project = Project.create(userId, referenceAnalysis.getTitle());
        project.updateHistoryVisibility(HistoryVisibility.HIDDEN);
        project.capturePlatformSnapshot(platform(referenceAnalysis.getPlatform()));
        project.updateWorkflowBinding(
                temporalWorkflowProperties.buildProjectWorkflowId(project.getProjectId().toString()), null);
        projectRepository.save(project);

        Map<String, Object> projectBrief = new LinkedHashMap<>();
        projectBrief.put("selectedCreationMode", "reference_template");
        projectBrief.put("referenceTemplate", referenceTemplate);
        projectBrief.put("referenceTemplatePayload", referenceTemplate);
        BriefVersion briefVersion = BriefVersion.create(
                project.getProjectId(),
                null,
                1,
                BriefStatus.APPROVED,
                "REFERENCE_V1",
                referenceAnalysis.getTitle(),
                projectBrief,
                Map.of(),
                Map.of(),
                "Reference guide generation");
        briefVersionRepository.save(briefVersion);
        project.updateActiveBriefVersion(briefVersion.getBriefVersionId());

        UUID startOutboxId = projectWorkflowOutboxService.enqueue(new ProjectWorkflowStartRequest(
                project.getProjectId(), userId, project.getTitle(), "reference-guide:" + referenceAnalysisId));
        ReferenceGuideGenerationOperation operation = ReferenceGuideGenerationOperation.admissionPending(
                userId,
                referenceAnalysisId,
                key,
                requestHash,
                request.outputProfile(),
                project.getProjectId(),
                briefVersion.getBriefVersionId(),
                startOutboxId);
        operationRepository.save(operation);
        return toResponse(operation);
    }

    @Transactional(readOnly = true)
    public ReferenceGuideGenerationResponse get(
            UUID userId,
            UUID referenceAnalysisId,
            UUID generationRequestId
    ) {
        ReferenceGuideGenerationOperation operation = operationRepository
                .findByGenerationRequestId(generationRequestId)
                .filter(candidate -> candidate.getUserId().equals(userId))
                .filter(candidate -> candidate.getReferenceAnalysisId().equals(referenceAnalysisId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "reference guide generation을 찾을 수 없습니다."));
        ReferenceAnalysis referenceAnalysis = referenceAnalysisRepository
                .findByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "reference analysis를 찾을 수 없습니다."));
        requireV2Compatible(referenceAnalysis);
        return toResponse(operation);
    }

    @EventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onProjectWorkflowStarted(ProjectWorkflowStartedEvent event) {
        operationRepository.findByProjectId(event.projectId()).ifPresent(operation -> {
            if (operation.getStatus() == ReferenceGuideGenerationOperationStatus.ADMISSION_PENDING) {
                operation.markWorkflowStarted(event.runId(), LocalDateTime.now());
                operationRepository.save(operation);
            }
            if (operation.getStatus() == ReferenceGuideGenerationOperationStatus.WORKFLOW_STARTED) {
                try {
                    enqueueRequestGenerationAfterStart(operation.getOperationId());
                } catch (RuntimeException exception) {
                    operation.markStartRecoveryRequired();
                    operationRepository.save(operation);
                    log.error("Reference guide request-generation recovery required: operation_id={}",
                            operation.getOperationId(), exception);
                }
            }
        });
    }

    @Transactional
    public void enqueueRequestGenerationAfterStart(UUID operationId) {
        ReferenceGuideGenerationOperation operation = operationRepository.findForUpdate(operationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "reference guide generation operation을 찾을 수 없습니다."));
        if (operation.getStatus() == ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED
                || operation.getStatus() == ReferenceGuideGenerationOperationStatus.COMPLETED
                || operation.getStatus() == ReferenceGuideGenerationOperationStatus.FAILED
                || operation.getStatus() == ReferenceGuideGenerationOperationStatus.CANCELLED
                || operation.getStatus() == ReferenceGuideGenerationOperationStatus.EXPIRED) {
            return;
        }
        if (operation.getStatus() == ReferenceGuideGenerationOperationStatus.ADMISSION_PENDING) {
            throw new IllegalStateException("ProjectWorkflow start가 아직 durable하지 않습니다.");
        }
        Project project = projectRepository.findByProjectIdAndUserIdForUpdate(
                        operation.getProjectId(), operation.getUserId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "internal project를 찾을 수 없습니다."));
        BriefVersion briefVersion = briefVersionRepository.findByBriefVersionIdAndProjectId(
                        operation.getBriefVersionId(), operation.getProjectId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "internal brief version을 찾을 수 없습니다."));
        ReferenceAnalysis referenceAnalysis = referenceAnalysisRepository
                .findByReferenceAnalysisIdAndUserId(operation.getReferenceAnalysisId(), operation.getUserId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "reference analysis를 찾을 수 없습니다."));
        requireV2Compatible(referenceAnalysis);
        Map<String, Object> referenceTemplate = objectMap(briefVersion.getProjectBrief().get("referenceTemplate"));

        GenerationRequest generationRequest = GenerationRequest.createReferenceGuide(
                project.getProjectId(), briefVersion.getBriefVersionId(), referenceTemplate);
        generationRequest.linkReferenceAnalysis(referenceAnalysis.getReferenceAnalysisId());
        generationRequest.updateStatus(GenerationStatus.PREPARING);
        generationRequestRepository.save(generationRequest);
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        projectRepository.save(project);

        CreditTier tier = CreditTier.THREE_MINUTE;
        CreditEvent creditEvent = creditService.deductCredit(
                operation.getUserId(),
                creditCostPolicy.generationCost(tier),
                "레퍼런스 촬영가이드 생성 시작 (" + tier.name() + ")",
                generationRequest.getGenerationRequestId());
        if (creditEvent == null || creditEvent.getEventId() == null) {
            throw new IllegalStateException("generation credit reservation이 생성되지 않았습니다.");
        }

        UUID requestGenerationOutboxId = projectWorkflowOutboxService.enqueue(
                new ProjectWorkflowCreateGenerationSignal(
                        project.getProjectId(),
                        generationRequest.getGenerationRequestId(),
                        briefVersion.getBriefVersionId(),
                        "single",
                        1,
                        "reference_template",
                        null,
                        null,
                        referenceTemplate
                ),
                operation.getIdempotencyKey());
        operation.markGenerationEnqueued(
                generationRequest.getGenerationRequestId(), creditEvent.getEventId(), requestGenerationOutboxId);
        operationRepository.save(operation);
    }

    public ReferenceGuideGenerationResponse toResponse(ReferenceGuideGenerationOperation operation) {
        if (operation.getGenerationRequestId() == null) {
            return ReferenceGuideGenerationResponse.queued(
                    operation.getReferenceAnalysisId(),
                    operation.getProjectId(),
                    operation.getCreatedAt(),
                    operation.getUpdatedAt());
        }
        GenerationRequest generationRequest = generationRequestRepository.findById(operation.getGenerationRequestId())
                .orElse(null);
        if (generationRequest == null) {
            return ReferenceGuideGenerationResponse.queued(
                    operation.getReferenceAnalysisId(), operation.getProjectId(),
                    operation.getCreatedAt(), operation.getUpdatedAt());
        }
        List<GeneratedArtifact> artifacts = generatedArtifactRepository
                .findByGenerationRequestIdOrderByCreatedAtAsc(generationRequest.getGenerationRequestId());
        GeneratedArtifactResponse guide = artifact(artifacts, GeneratedArtifactType.GUIDE_JSON);
        GeneratedArtifactResponse script = artifact(artifacts, GeneratedArtifactType.SCRIPT_MD);
        FailureSurfaceResponse failure = failure(operation, generationRequest);
        return new ReferenceGuideGenerationResponse(
                operation.getReferenceAnalysisId(),
                operation.getProjectId(),
                generationRequest.getGenerationRequestId(),
                generationRequest.getStatus().name(),
                guide,
                script,
                failure,
                operation.getCreatedAt(),
                operation.getUpdatedAt());
    }

    private FailureSurfaceResponse failure(
            ReferenceGuideGenerationOperation operation,
            GenerationRequest request
    ) {
        if (request.getStatus() != GenerationStatus.FAILED && request.getStatus() != GenerationStatus.CANCELLED) {
            return null;
        }
        return generationViewRepository.findById(operation.getProjectId())
                .map(view -> new FailureSurfaceResponse(
                        ProjectCurrentStep.GENERATION.name(),
                        view.getFailureCategory(),
                        view.getFailureSummary(),
                        view.getFailureRetryable(),
                        view.getFailureSuggestedAction(),
                        view.getFailureSource(),
                        view.getFailureOccurredAt(),
                        request.getLastErrorCode(),
                        request.getLastErrorMessage()))
                .orElse(null);
    }

    private GeneratedArtifactResponse artifact(List<GeneratedArtifact> artifacts, GeneratedArtifactType type) {
        return artifacts.stream()
                .filter(artifact -> artifact.getArtifactType() == type)
                .findFirst()
                .map(GeneratedArtifactResponse::from)
                .orElse(null);
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, item) -> {
            if (key != null) result.put(key.toString(), item);
        });
        return result;
    }

    private ProjectPlatformType platform(String raw) {
        try {
            return ProjectPlatformType.valueOf(raw.trim().toUpperCase());
        } catch (RuntimeException exception) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "지원하지 않는 Reference platform입니다.");
        }
    }

    private String requireKey(String key) {
        if (!StringUtils.hasText(key)) {
            throw new BusinessException(ErrorCode.GENERATION_IDEMPOTENCY_KEY_REQUIRED);
        }
        String normalized = key.trim();
        if (normalized.length() > 128 || normalized.chars().anyMatch(value -> value < 0x20 || value > 0x7e)) {
            throw new BusinessException(ErrorCode.GENERATION_IDEMPOTENCY_KEY_REQUIRED);
        }
        return normalized;
    }

    private void requireV2Compatible(ReferenceAnalysis referenceAnalysis) {
        if (!templateAssembler.isV2Compatible(referenceAnalysis)) {
            throw new BusinessException(ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
        }
    }

    private String requestHash(UUID userId, UUID referenceAnalysisId, String outputProfile, String key) {
        try {
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("userId", userId);
            canonical.put("referenceAnalysisId", referenceAnalysisId);
            canonical.put("outputProfile", outputProfile);
            canonical.put("idempotencyKey", key);
            String json = objectMapper.writer()
                    .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsString(canonical);
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("reference guide request hash를 만들 수 없습니다.", exception);
        }
    }
}
