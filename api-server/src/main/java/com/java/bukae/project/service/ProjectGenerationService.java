package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.dto.response.GeneratedArtifactResponse;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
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
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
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
    private static final int MAX_REFERENCE_TEMPLATE_PAYLOAD_BYTES = 65_536;
    private static final String DIRECT_SOURCE_TYPE = "BENCHMARK";
    private static final String DIRECT_OUTPUT_PROFILE = "SHOOTING_GUIDE_SCRIPT_V1";
    private static final String DIRECT_GENERATION_MODE = "DIRECT_BENCHMARK_V1";
    private static final String DIRECT_PAYLOAD_VERSION = "direct-benchmark-generation.v1";
    private static final String DIRECT_OPERATION = "DIRECT_BENCHMARK_GENERATION";

    private final ProjectRepository projectRepository;
    private final ProjectRetentionGuard projectRetentionGuard;
    private final GenerationRequestRepository generationRequestRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final GenerationViewRepository generationViewRepository;
    private final ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator;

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
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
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

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
        return project != null ? project : projectRepository.findById(projectId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }
}
