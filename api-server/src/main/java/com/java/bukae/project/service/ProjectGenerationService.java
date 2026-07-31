package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.dto.response.GeneratedArtifactResponse;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.project.entity.SelectedCreationMode;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditTier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.HexFormat;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectGenerationService {

    private static final String PROMPT_BUNDLE_VERSION = "mvp.prompt.v1";
    private static final String MODEL_ROUTE_VERSION = "template.route.v1";
    private static final int MAX_REFERENCE_TEMPLATE_PAYLOAD_BYTES = 65_536;
    private static final String DIRECT_SOURCE_TYPE = "BENCHMARK";
    private static final String DIRECT_OUTPUT_PROFILE = "SHOOTING_GUIDE_SCRIPT_V1";
    private static final String DIRECT_GENERATION_MODE = "DIRECT_BENCHMARK_V1";
    private static final String DIRECT_PAYLOAD_VERSION = "direct-benchmark-generation.v1";
    private static final String DIRECT_OPERATION = "DIRECT_BENCHMARK_GENERATION";

    private final ProjectRepository projectRepository;
    private final ProjectRetentionGuard projectRetentionGuard;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final BriefVersionRepository briefVersionRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final GenerationViewRepository generationViewRepository;
    private final ReferenceTemplatePreparationRepository referenceTemplatePreparationRepository;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final ProductEventRecorder productEventRecorder;
    private final ProjectCommandReservationService commandReservationService;
    private final ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator;
    private final CreditService creditService;
    private final CreditCostPolicy creditCostPolicy;

    @Value("${app.project-retention.require-generation-platform:false}")
    private boolean requireGenerationPlatform;

    @Transactional
    public GenerationResponse createGeneration(UUID projectId, UUID userId, CreateGenerationRequest request) {
        return createGeneration(projectId, userId, request, null);
    }

    @Transactional
    public GenerationResponse createGeneration(
            UUID projectId,
            UUID userId,
            CreateGenerationRequest request,
            String idempotencyKey
    ) {
        if (request == null) {
            request = new CreateGenerationRequest(null, null, null);
        }
        Project project = findOwnedProjectOrThrow(projectId, userId);
        DirectRequestMetadata directRequest = request.isDirectBenchmark()
                ? resolveDirectRequestMetadata(projectId, request, idempotencyKey)
                : null;
        if (directRequest != null) {
            Optional<GenerationRequest> existing = generationRequestRepository
                    .findDirectByProjectIdAndGenerationModeAndIdempotencyKey(
                            projectId,
                            DIRECT_GENERATION_MODE,
                            directRequest.idempotencyKey()
                    );
            if (existing.isPresent()) {
                GenerationRequest existingRequest = existing.get();
                String existingHash = directMetadataValue(existingRequest, "directRequestHash");
                if (!Objects.equals(existingHash, directRequest.requestHash())) {
                    throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                            "동일한 Idempotency-Key에 다른 direct benchmark generation 요청이 사용되었습니다.");
                }
                log.info("direct benchmark generation idempotency replay: project_id={} generation_request_id={}",
                        projectId, existingRequest.getGenerationRequestId());
                return generationResponse(existingRequest, project);
            }
        }
        if (project.getStatus() == ProjectStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "완료된 프로젝트는 다시 생성할 수 없습니다.");
        }
        ProjectPlatformType platformType = request != null ? request.platformType() : null;
        if (project.getPlatformType() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "project platform snapshot이 없어 generation을 재개할 수 없습니다.");
        }
        if (!directRequestPresent(request) && platformType == null && requireGenerationPlatform) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "platformType은 필수입니다.");
        }
        if (platformType == null && !directRequestPresent(request)) {
            log.warn("generation platform 누락을 compatibility mode로 저장합니다: project_id={}", projectId);
        } else if (!directRequestPresent(request) && project.getPlatformType() != platformType) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "platformType과 project platform snapshot이 일치하지 않습니다.");
        }
        boolean directBenchmark = directRequest != null;
        int variantCount = directBenchmark ? 1 : (request.variantCount() != null ? request.variantCount() : 1);
        String generationMode = directBenchmark
                ? DIRECT_GENERATION_MODE
                : (hasText(request.generationMode()) ? request.generationMode().trim() : "single");
        GenerationCreationContext creationContext = directBenchmark
                ? resolveDirectBenchmarkContext(projectId, request, directRequest)
                : resolveCreationContext(projectId, request);
        if (!directBenchmark) {
            validatePlatformConsistency(projectId, platformType, creationContext.benchmarkAnalysisId());
        }

        if (project.getStatus() == ProjectStatus.GENERATION_IN_PROGRESS) {
            return resolveDuplicateInFlightGeneration(
                    project,
                    request.briefVersionId(),
                    generationMode,
                    variantCount,
                    creationContext
            );
        }
        assertGenerationEntryReady(project);

        BriefVersion briefVersion = resolveApprovedBrief(project, request.briefVersionId(), userId);
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                directBenchmark ? DIRECT_OPERATION : "request_generation",
                reservationPayload(
                        projectId,
                        briefVersion,
                        generationMode,
                        variantCount,
                        creationContext,
                        directRequest
                )
        );

        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, GenerationStatus.PREPARING, "최종 기획안 기준으로 생성을 시작했습니다.");
        projectViewRepository.save(projectView);

        GenerationRequest generationRequest = GenerationRequest.create(
                projectId,
                briefVersion.getBriefVersionId(),
                generationMode,
                variantCount,
                PROMPT_BUNDLE_VERSION,
                MODEL_ROUTE_VERSION,
                creationContext.selectedCreationMode(),
                creationContext.benchmarkAnalysisId(),
                platformType,
                creationContext.referenceTemplatePreparationId(),
                creationContext.referenceTemplatePayload()
        );
        generationRequest.updateStatus(GenerationStatus.PREPARING);
        generationRequestRepository.save(generationRequest);
        CreditTier creditTier = resolveGenerationCreditTier(projectId);
        creditService.deductCredit(
                userId,
                creditCostPolicy.generationCost(creditTier),
                "촬영가이드 생성 시작 (" + creditTier.name() + ")",
                generationRequest.getGenerationRequestId()
        );

        Map<String, Object> generationAuditMetadata = generationAuditMetadata(creationContext);
        Map<String, Object> projectEventPayload = new LinkedHashMap<>();
        projectEventPayload.put("generationRequestId", generationRequest.getGenerationRequestId().toString());
        projectEventPayload.put("briefVersionId", briefVersion.getBriefVersionId().toString());
        projectEventPayload.put("selectedCreationMode", creationContext.selectedCreationMode().wireValue());
        projectEventPayload.putAll(generationAuditMetadata);
        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.GENERATION_STARTED,
                "생성이 시작되었습니다.",
                projectEventPayload
        ));
        Map<String, Object> productEventPayload = new LinkedHashMap<>();
        productEventPayload.put("generation_request_id", generationRequest.getGenerationRequestId().toString());
        productEventPayload.put("brief_version_id", briefVersion.getBriefVersionId().toString());
        productEventPayload.put("generation_mode", generationMode);
        productEventPayload.put("variant_count", variantCount);
        productEventPayload.put("selected_creation_mode", creationContext.selectedCreationMode().wireValue());
        productEventPayload.putAll(generationAuditMetadata);
        productEventRecorder.recordProjectEvent(
                "generation:start",
                userId,
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                productEventPayload
        );

        GenerationView generationView = generationViewRepository.findById(projectId)
                .orElseGet(() -> GenerationView.create(projectId));
        generationView.update(
                generationRequest.getGenerationRequestId(),
                GenerationStatus.PREPARING,
                null,
                null,
                List.of(),
                null
        );
        generationViewRepository.save(generationView);

        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, GenerationStatus.PREPARING, "최종 기획안 기준으로 생성을 준비 중입니다.");
        projectViewRepository.save(projectView);

        ProjectWorkflowCreateGenerationSignal generationSignal = new ProjectWorkflowCreateGenerationSignal(
                projectId,
                generationRequest.getGenerationRequestId(),
                briefVersion.getBriefVersionId(),
                generationMode,
                variantCount,
                creationContext.selectedCreationMode().wireValue(),
                creationContext.benchmarkAnalysisId(),
                creationContext.referenceTemplatePreparationId(),
                creationContext.referenceTemplatePayload(),
                directBenchmark ? DIRECT_PAYLOAD_VERSION : null,
                directBenchmark ? DIRECT_SOURCE_TYPE : null,
                directBenchmark ? DIRECT_OUTPUT_PROFILE : null
        );
        if (directRequest != null) {
            projectWorkflowOutboxService.enqueue(
                    generationSignal,
                    directRequest.idempotencyKey() + ":" + directRequest.requestHash()
            );
        } else {
            projectWorkflowOutboxService.enqueue(generationSignal);
        }

        return GenerationResponse.from(
                generationRequest,
                null,
                null,
                Map.of(),
                "",
                List.of(),
                null,
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
    }

    private GenerationResponse generationResponse(GenerationRequest generationRequest, Project project) {
        return GenerationResponse.from(
                generationRequest,
                null,
                null,
                Map.of(),
                "",
                List.of(),
                null,
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
    }

    private boolean directRequestPresent(CreateGenerationRequest request) {
        return request != null && request.isDirectBenchmark();
    }

    private DirectRequestMetadata resolveDirectRequestMetadata(
            UUID projectId,
            CreateGenerationRequest request,
            String idempotencyKey
    ) {
        if (!DIRECT_SOURCE_TYPE.equals(request.sourceType())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "sourceType은 BENCHMARK만 지원합니다.");
        }
        if (!DIRECT_OUTPUT_PROFILE.equals(request.outputProfile())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "outputProfile은 SHOOTING_GUIDE_SCRIPT_V1만 지원합니다.");
        }
        if (request.benchmarkAnalysisId() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "direct benchmark generation에는 benchmarkAnalysisId가 필요합니다.");
        }
        if (request.briefVersionId() != null
                || request.generationMode() != null
                || request.variantCount() != null
                || request.platformType() != null
                || request.selectedCreationMode() != null
                || request.referenceTemplatePreparationId() != null
                || request.referenceTemplatePayload() != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                    "direct benchmark generation은 sourceType, benchmarkAnalysisId, outputProfile만 받습니다.");
        }
        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
        return new DirectRequestMetadata(normalizedKey, directRequestHash(projectId, request.benchmarkAnalysisId()));
    }

    private String normalizeIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "direct benchmark generation에는 Idempotency-Key가 필요합니다.");
        }
        String normalized = idempotencyKey.trim();
        if (normalized.getBytes(StandardCharsets.UTF_8).length > 128
                || normalized.chars().anyMatch(value -> value < 0x20 || value > 0x7e)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "Idempotency-Key는 1-128 ASCII bytes여야 합니다.");
        }
        return normalized;
    }

    private String directRequestHash(UUID projectId, UUID benchmarkAnalysisId) {
        String canonicalRequest = "{\"sourceType\":\"BENCHMARK\","
                + "\"projectId\":\"" + projectId + "\","
                + "\"benchmarkAnalysisId\":\"" + benchmarkAnalysisId + "\","
                + "\"outputProfile\":\"SHOOTING_GUIDE_SCRIPT_V1\"}";
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("direct benchmark generation request hash 생성에 실패했습니다.", exception);
        }
    }

    private GenerationCreationContext resolveDirectBenchmarkContext(
            UUID projectId,
            CreateGenerationRequest request,
            DirectRequestMetadata directRequest
    ) {
        BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findById(request.benchmarkAnalysisId())
                .filter(candidate -> projectId.equals(candidate.getProjectId()))
                .filter(candidate -> candidate.getStatus() == BenchmarkAnalysisStatus.COMPLETED)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        "프로젝트의 완료된 benchmark analysis만 direct generation에 사용할 수 있습니다."
                ));
        return new GenerationCreationContext(
                SelectedCreationMode.STANDARD,
                analysis.getBenchmarkAnalysisId(),
                null,
                directRequest.auditMetadata()
        );
    }

    private Map<String, Object> reservationPayload(
            UUID projectId,
            BriefVersion briefVersion,
            String generationMode,
            int variantCount,
            GenerationCreationContext creationContext,
            DirectRequestMetadata directRequest
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("projectId", projectId.toString());
        payload.put("briefVersionId", briefVersion.getBriefVersionId().toString());
        payload.put("generationMode", generationMode);
        payload.put("variantCount", variantCount);
        payload.put("selectedCreationMode", creationContext.selectedCreationMode().wireValue());
        if (directRequest != null) {
            payload.putAll(directRequest.auditMetadata());
        }
        return payload;
    }

    private Map<String, Object> generationAuditMetadata(GenerationCreationContext creationContext) {
        if (creationContext.referenceTemplatePayload() == null
                || !creationContext.referenceTemplatePayload().containsKey("directIdempotencyKey")) {
            return Map.of();
        }
        return new LinkedHashMap<>(creationContext.referenceTemplatePayload());
    }

    private String directMetadataValue(GenerationRequest generationRequest, String key) {
        Map<String, Object> payload = generationRequest.getReferenceTemplatePayload();
        Object value = payload != null ? payload.get(key) : null;
        return value != null ? value.toString() : null;
    }

    private GenerationResponse resolveDuplicateInFlightGeneration(
            Project project,
            UUID requestedBriefVersionId,
            String generationMode,
            int variantCount,
            GenerationCreationContext creationContext
    ) {
        GenerationRequest latestRequest = generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 생성이 진행 중입니다."));
        UUID expectedBriefVersionId = requestedBriefVersionId != null
                ? requestedBriefVersionId
                : project.getActiveBriefVersionId();
        if (expectedBriefVersionId != null
                && Objects.equals(latestRequest.getBriefVersionId(), expectedBriefVersionId)
                && Objects.equals(latestRequest.getGenerationMode(), generationMode)
                && Objects.equals(latestRequest.getVariantCount(), variantCount)
                && Objects.equals(
                        SelectedCreationMode.defaultIfNull(latestRequest.getSelectedCreationMode()),
                        creationContext.selectedCreationMode()
                )
                && Objects.equals(latestRequest.getBenchmarkAnalysisId(), creationContext.benchmarkAnalysisId())
                && Objects.equals(latestRequest.getReferenceTemplatePreparationId(), creationContext.referenceTemplatePreparationId())) {
            log.info("generation in-flight 중복 요청 무시: project_id={} generation_request_id={}",
                    project.getProjectId(), latestRequest.getGenerationRequestId());
            return GenerationResponse.from(
                    latestRequest,
                    null,
                    null,
                    Map.of(),
                    "",
                    List.of(),
                    null,
                    project.getStatus().name(),
                    project.getCurrentStep().name()
            );
        }
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 생성이 진행 중입니다.");
    }

    private void assertGenerationEntryReady(Project project) {
        ProjectStatus status = project.getStatus();
        ProjectCurrentStep currentStep = project.getCurrentStep();
        boolean readyForGeneration = status == ProjectStatus.BRIEF_APPROVED && currentStep == ProjectCurrentStep.GENERATION;
        boolean legacyReviewReady = status == ProjectStatus.BRIEF_REVIEW_READY && currentStep == ProjectCurrentStep.BRIEF_REVIEW;
        boolean retryableGenerationFailure = status == ProjectStatus.FAILED
                && currentStep == ProjectCurrentStep.GENERATION
                && isRetryableGenerationFailure(project.getProjectId());
        if (readyForGeneration || legacyReviewReady || retryableGenerationFailure) {
            return;
        }
        throw new BusinessException(
                ErrorCode.INVALID_INPUT_VALUE,
                "최종 기획안 확정이 완료된 뒤 촬영가이드와 스크립트를 생성할 수 있습니다. "
                        + "현재 상태: status=" + (status != null ? status.name() : "UNKNOWN")
                        + ", currentStep=" + (currentStep != null ? currentStep.name() : "UNKNOWN")
        );
    }

    private boolean isRetryableGenerationFailure(UUID projectId) {
        GenerationView generationView = generationViewRepository.findById(projectId).orElse(null);
        return generationView != null
                && Boolean.TRUE.equals(generationView.getFailureRetryable())
                && "generation".equalsIgnoreCase(generationView.getFailureSource());
    }

    private CreditTier resolveGenerationCreditTier(UUID projectId) {
        Optional<BenchmarkSubmission> latestSubmission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId);
        BenchmarkSubmission submission = latestSubmission != null ? latestSubmission.orElse(null) : null;
        if (submission == null || submission.getCreditTier() == null) {
            return CreditTier.THREE_MINUTE;
        }
        try {
            return CreditTier.valueOf(submission.getCreditTier());
        } catch (IllegalArgumentException ignored) {
            return creditCostPolicy.tierForDurationSec(submission.getSourceDurationSec());
        }
    }

    private GenerationCreationContext resolveCreationContext(UUID projectId, CreateGenerationRequest request) {
        SelectedCreationMode selectedCreationMode = resolveSelectedCreationMode(request.selectedCreationMode());
        Map<String, Object> referenceTemplatePayload = copyObjectMap(request.referenceTemplatePayload());
        validateReferenceTemplatePayloadSize(referenceTemplatePayload);

        if (selectedCreationMode != SelectedCreationMode.REFERENCE_TEMPLATE) {
            return new GenerationCreationContext(selectedCreationMode, null, null, Map.of());
        }

        UUID preparationId = request.referenceTemplatePreparationId();
        if (preparationId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "reference_template 생성은 referenceTemplatePreparationId가 필요합니다.");
        }
        ReferenceTemplatePreparation preparation = referenceTemplatePreparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "레퍼런스 템플릿 준비 요청을 찾을 수 없습니다."));
        if (preparation.getStatus() != ReferenceTemplatePreparationStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "완료된 레퍼런스 템플릿 준비 결과만 generation에 사용할 수 있습니다.");
        }
        UUID benchmarkAnalysisId = request.benchmarkAnalysisId() != null
                ? request.benchmarkAnalysisId()
                : preparation.getBenchmarkAnalysisId();
        if (!Objects.equals(benchmarkAnalysisId, preparation.getBenchmarkAnalysisId())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "benchmarkAnalysisId와 referenceTemplatePreparationId가 서로 일치하지 않습니다.");
        }
        return new GenerationCreationContext(
                selectedCreationMode,
                benchmarkAnalysisId,
                preparation.getPreparationId(),
                referenceTemplatePayload
        );
    }

    private void validatePlatformConsistency(
            UUID projectId,
            ProjectPlatformType requestedPlatform,
            UUID benchmarkAnalysisId
    ) {
        if (benchmarkAnalysisId == null || requestedPlatform == null) {
            return;
        }
        BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findById(benchmarkAnalysisId)
                .filter(candidate -> projectId.equals(candidate.getProjectId()))
                .filter(candidate -> candidate.getStatus() == BenchmarkAnalysisStatus.COMPLETED)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        "benchmarkAnalysisId가 프로젝트의 완료 분석과 일치하지 않습니다."
                ));
        if (analysis.getBenchmarkSubmissionId() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "reference template의 platform 증거가 없습니다.");
        }
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findById(analysis.getBenchmarkSubmissionId())
                .filter(candidate -> projectId.equals(candidate.getProjectId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "reference template의 submission 연결이 없습니다."));
        if (submission.getPlatformType() == null || !requestedPlatform.name().equals(submission.getPlatformType().name())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "platformType과 reference template source가 일치하지 않습니다.");
        }
    }

    private SelectedCreationMode resolveSelectedCreationMode(String rawMode) {
        try {
            return SelectedCreationMode.defaultIfNull(SelectedCreationMode.fromWireValue(rawMode));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, exception.getMessage());
        }
    }

    private void validateReferenceTemplatePayloadSize(Map<String, Object> referenceTemplatePayload) {
        if (referenceTemplatePayload == null || referenceTemplatePayload.isEmpty()) {
            return;
        }
        int byteSize = referenceTemplatePayload.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (byteSize > MAX_REFERENCE_TEMPLATE_PAYLOAD_BYTES) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "referenceTemplatePayload는 64KB를 초과할 수 없습니다.");
        }
    }

    public GenerationResponse getGeneration(UUID projectId, UUID generationRequestId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        GenerationRequest generationRequest = generationRequestRepository.findByGenerationRequestIdAndProjectId(generationRequestId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "generation request를 찾을 수 없습니다."));

        List<GeneratedArtifact> artifacts = generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(generationRequestId);
        Map<String, Object> guidePreview = referenceCaptureUrlHydrator.hydrateReferenceCaptureUrls(
                extractGuidePreview(artifacts),
                projectId,
                generationRequestId
        );
        String scriptPreview = extractScriptPreview(artifacts, guidePreview);
        GenerationView generationView = generationViewRepository.findById(projectId).orElse(null);

        return GenerationResponse.from(
                generationRequest,
                findArtifactUrl(artifacts, GeneratedArtifactType.GUIDE_JSON),
                findArtifactUrl(artifacts, GeneratedArtifactType.SCRIPT_MD),
                guidePreview,
                scriptPreview,
                artifacts.stream().map(GeneratedArtifactResponse::from).toList(),
                generationView != null && generationView.getFailureSummary() != null
                        ? new FailureSurfaceResponse(
                                project.getCurrentStep() != null ? project.getCurrentStep().name() : null,
                                generationView.getFailureCategory(),
                                generationView.getFailureSummary(),
                                generationView.getFailureRetryable(),
                                generationView.getFailureSuggestedAction(),
                                generationView.getFailureSource(),
                                generationView.getFailureOccurredAt(),
                                generationRequest.getLastErrorCode(),
                                generationRequest.getLastErrorMessage()
                        )
                        : null,
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
    }

    public GeneratedArtifact getArtifact(UUID projectId, UUID generationRequestId, GeneratedArtifactType artifactType, UUID userId) {
        findOwnedProjectOrThrow(projectId, userId);
        return generatedArtifactRepository.findByGenerationRequestIdAndProjectIdAndArtifactType(
                        generationRequestId,
                        projectId,
                        artifactType
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "산출물 아티팩트를 찾을 수 없습니다."));
    }

    private BriefVersion resolveApprovedBrief(Project project, UUID requestedBriefVersionId, UUID userId) {
        UUID projectId = project.getProjectId();
        UUID briefVersionId = requestedBriefVersionId != null ? requestedBriefVersionId : project.getActiveBriefVersionId();
        BriefVersion briefVersion;
        if (briefVersionId == null) {
            briefVersion = briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "생성 가능한 최종 기획안이 없습니다."));
        } else {
            briefVersion = briefVersionRepository.findByBriefVersionIdAndProjectId(briefVersionId, projectId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "브리프 버전을 찾을 수 없습니다."));
        }
        if (briefVersion.getStatus() == BriefStatus.REVIEW_READY) {
            briefVersion.markApproved(userId);
            briefVersionRepository.save(briefVersion);
            project.updateActiveBriefVersion(briefVersion.getBriefVersionId());
            project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        }
        if (briefVersion.getStatus() != BriefStatus.APPROVED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "최종 기획안 생성이 완료된 뒤 촬영가이드와 스크립트를 생성할 수 있습니다.");
        }
        return briefVersion;
    }

    private Map<String, Object> extractGuidePreview(List<GeneratedArtifact> artifacts) {
        for (GeneratedArtifact artifact : artifacts) {
            if (artifact.getArtifactType() == GeneratedArtifactType.GUIDE_JSON
                    && artifact.getMetadata() != null
                    && artifact.getMetadata().get("content") instanceof Map<?, ?> content) {
                Map<String, Object> result = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : content.entrySet()) {
                    if (entry.getKey() != null) {
                        result.put(entry.getKey().toString(), entry.getValue());
                    }
                }
                return result;
            }
        }
        return Map.of();
    }

    private String extractScriptPreview(List<GeneratedArtifact> artifacts, Map<String, Object> guidePreview) {
        for (GeneratedArtifact artifact : artifacts) {
            if (artifact.getArtifactType() == GeneratedArtifactType.SCRIPT_MD
                    && artifact.getMetadata() != null
                    && artifact.getMetadata().get("content") != null) {
                String content = artifact.getMetadata().get("content").toString();
                if (!content.isBlank()) {
                    return content;
                }
            }
        }
        String guideMarkdown = stringValue(guidePreview.get("script_markdown"));
        if (!guideMarkdown.isBlank()) {
            return guideMarkdown;
        }
        Map<String, Object> scriptPayload = copyObjectMap(guidePreview.get("script_payload"));
        return stringValue(scriptPayload.get("markdown_table"));
    }

    private Map<String, Object> copyObjectMap(Object value) {
        if (!(value instanceof Map<?, ?> rawMap)) {
            return Map.of();
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return "";
        }
        String normalized = value.toString().trim();
        return normalized;
    }

    private String findArtifactUrl(List<GeneratedArtifact> artifacts, GeneratedArtifactType artifactType) {
        return artifacts.stream()
                .filter(artifact -> artifact.getArtifactType() == artifactType)
                .map(GeneratedArtifact::getPublicUrl)
                .findFirst()
                .orElse(null);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record GenerationCreationContext(
            SelectedCreationMode selectedCreationMode,
            UUID benchmarkAnalysisId,
            UUID referenceTemplatePreparationId,
            Map<String, Object> referenceTemplatePayload
    ) {
    }

    private record DirectRequestMetadata(String idempotencyKey, String requestHash) {

        private Map<String, Object> auditMetadata() {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("directSourceType", DIRECT_SOURCE_TYPE);
            metadata.put("directOutputProfile", DIRECT_OUTPUT_PROFILE);
            metadata.put("directPayloadVersion", DIRECT_PAYLOAD_VERSION);
            metadata.put("directIdempotencyKey", idempotencyKey);
            metadata.put("directRequestHash", requestHash);
            return metadata;
        }
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
        return project != null ? project : projectRepository.findById(projectId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }
}
