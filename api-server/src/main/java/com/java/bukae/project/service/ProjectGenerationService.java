package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.dto.response.GeneratedArtifactResponse;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectGenerationService {

    private static final String PROMPT_BUNDLE_VERSION = "mvp.prompt.v1";
    private static final String MODEL_ROUTE_VERSION = "template.route.v1";

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final BriefVersionRepository briefVersionRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final GenerationViewRepository generationViewRepository;
    private final TemporalWorkflowGateway temporalWorkflowGateway;

    @Transactional
    public GenerationResponse createGeneration(UUID projectId, UUID userId, CreateGenerationRequest request) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        if (project.getStatus() == ProjectStatus.GENERATION_IN_PROGRESS) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 생성이 진행 중입니다.");
        }
        assertGenerationEntryReady(project);

        BriefVersion briefVersion = resolveApprovedBrief(project, request.briefVersionId(), userId);

        int variantCount = request.variantCount() != null ? request.variantCount() : 1;
        String generationMode = hasText(request.generationMode()) ? request.generationMode().trim() : "single";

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
                MODEL_ROUTE_VERSION
        );
        generationRequest.updateStatus(GenerationStatus.PREPARING);
        generationRequestRepository.save(generationRequest);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.GENERATION_STARTED,
                "생성이 시작되었습니다.",
                Map.of(
                        "generationRequestId", generationRequest.getGenerationRequestId().toString(),
                        "briefVersionId", briefVersion.getBriefVersionId().toString()
                )
        ));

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
                variantCount
        );
        dispatchGenerationSignalAfterCommit(generationSignal);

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

    private void dispatchGenerationSignalAfterCommit(ProjectWorkflowCreateGenerationSignal signal) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            dispatchGenerationSignal(signal, true);
            return;
        }

        log.info(
                "generation Temporal signal after-commit 등록: project_id={} generation_request_id={} brief_version_id={} generation_mode={} variant_count={}",
                signal.projectId(),
                signal.generationRequestId(),
                signal.briefVersionId(),
                signal.generationMode(),
                signal.variantCount()
        );
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                dispatchGenerationSignal(signal, false);
            }
        });
    }

    private void dispatchGenerationSignal(ProjectWorkflowCreateGenerationSignal signal, boolean rethrow) {
        try {
            temporalWorkflowGateway.requestGeneration(signal);
        } catch (RuntimeException exception) {
            log.error(
                    "generation Temporal signal 전송 실패: project_id={} generation_request_id={} brief_version_id={} generation_mode={} variant_count={}",
                    signal.projectId(),
                    signal.generationRequestId(),
                    signal.briefVersionId(),
                    signal.generationMode(),
                    signal.variantCount(),
                    exception
            );
            if (rethrow) {
                throw exception;
            }
        }
    }

    private void assertGenerationEntryReady(Project project) {
        ProjectStatus status = project.getStatus();
        ProjectCurrentStep currentStep = project.getCurrentStep();
        boolean readyForGeneration = status == ProjectStatus.BRIEF_APPROVED && currentStep == ProjectCurrentStep.GENERATION;
        boolean legacyReviewReady = status == ProjectStatus.BRIEF_REVIEW_READY && currentStep == ProjectCurrentStep.BRIEF_REVIEW;
        if (readyForGeneration || legacyReviewReady) {
            return;
        }
        throw new BusinessException(
                ErrorCode.INVALID_INPUT_VALUE,
                "최종 기획안 확정이 완료된 뒤 촬영가이드와 스크립트를 생성할 수 있습니다. "
                        + "현재 상태: status=" + (status != null ? status.name() : "UNKNOWN")
                        + ", currentStep=" + (currentStep != null ? currentStep.name() : "UNKNOWN")
        );
    }

    public GenerationResponse getGeneration(UUID projectId, UUID generationRequestId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        GenerationRequest generationRequest = generationRequestRepository.findByGenerationRequestIdAndProjectId(generationRequestId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "generation request를 찾을 수 없습니다."));

        List<GeneratedArtifact> artifacts = generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(generationRequestId);
        Map<String, Object> guidePreview = extractGuidePreview(artifacts);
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

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));

        if (!project.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "해당 프로젝트에 접근할 권한이 없습니다.");
        }
        return project;
    }
}
