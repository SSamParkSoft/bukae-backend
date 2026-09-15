package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.CreateReferenceTemplatePreparationRequest;
import com.java.bukae.project.dto.response.ReferenceTemplatePreparationResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectReferenceTemplatePreparationService {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionGuard projectRetentionGuard;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final ReferenceTemplatePreparationRepository preparationRepository;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final AccountLifecycleFence lifecycleFence;
    private final PlanAccessService planAccessService;

    @Transactional
    public ReferenceTemplatePreparationResponse createPreparation(
            UUID projectId,
            UUID userId,
            CreateReferenceTemplatePreparationRequest request
    ) {
        lifecycleFence.lockActive(userId);
        Project project = findOwnedProjectOrThrow(projectId, userId);
        BenchmarkAnalysis benchmarkAnalysis = resolveCompletedBenchmarkAnalysis(projectId, request);
        String scriptSourceChoice = resolveScriptSourceChoice(request);

        ReferenceTemplatePreparation existing = preparationRepository
                .findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
                        projectId,
                        benchmarkAnalysis.getBenchmarkAnalysisId(),
                        List.of(
                                ReferenceTemplatePreparationStatus.QUEUED,
                                ReferenceTemplatePreparationStatus.PREPARING,
                                ReferenceTemplatePreparationStatus.COMPLETED
                        )
                )
                .orElse(null);
        if (existing != null && hasSameScriptSourceChoice(existing, scriptSourceChoice)) {
            return ReferenceTemplatePreparationResponse.from(existing);
        }

        Map<String, Object> requestPayload = Map.of(
                "benchmarkAnalysisId", benchmarkAnalysis.getBenchmarkAnalysisId().toString(),
                "scriptSourceChoice", scriptSourceChoice
        );
        ReferenceTemplatePreparation preparation = ReferenceTemplatePreparation.create(
                project.getProjectId(),
                benchmarkAnalysis.getBenchmarkAnalysisId(),
                requestPayload
        );
        preparation.markPreparing();
        planAccessService.admit(
                userId,
                PlanOperationType.REFERENCE_TEMPLATE,
                preparation.getPreparationId(),
                PlanResourceType.PROJECT,
                projectId,
                true
        );
        preparationRepository.save(preparation);

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowPrepareReferenceTemplateSignal(
                projectId,
                preparation.getPreparationId(),
                benchmarkAnalysis.getBenchmarkAnalysisId(),
                scriptSourceChoice
        ));

        return ReferenceTemplatePreparationResponse.from(preparation);
    }

    public ReferenceTemplatePreparationResponse getPreparation(UUID projectId, UUID preparationId, UUID userId) {
        findOwnedProjectOrThrow(projectId, userId);
        ReferenceTemplatePreparation preparation = preparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "레퍼런스 템플릿 준비 요청을 찾을 수 없습니다."));
        return ReferenceTemplatePreparationResponse.from(preparation);
    }

    private BenchmarkAnalysis resolveCompletedBenchmarkAnalysis(
            UUID projectId,
            CreateReferenceTemplatePreparationRequest request
    ) {
        UUID requestedBenchmarkAnalysisId = request != null ? request.benchmarkAnalysisId() : null;
        if (requestedBenchmarkAnalysisId != null) {
            BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findById(requestedBenchmarkAnalysisId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다."));
            if (!projectId.equals(analysis.getProjectId())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다.");
            }
            if (analysis.getStatus() != BenchmarkAnalysisStatus.COMPLETED) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "완료된 benchmark analysis만 템플릿 준비에 사용할 수 있습니다.");
            }
            return analysis;
        }
        return benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                        projectId,
                        BenchmarkAnalysisStatus.COMPLETED
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "완료된 benchmark analysis가 없습니다."));
    }

    private String resolveScriptSourceChoice(CreateReferenceTemplatePreparationRequest request) {
        String value = request != null ? request.scriptSourceChoice() : null;
        if ("narration".equals(value)) {
            return "narration";
        }
        return "subtitle";
    }

    private boolean hasSameScriptSourceChoice(
            ReferenceTemplatePreparation preparation,
            String scriptSourceChoice
    ) {
        Object storedValue = preparation.getRequestPayload() != null
                ? preparation.getRequestPayload().get("scriptSourceChoice")
                : null;
        String storedChoice = storedValue instanceof String value ? value : "subtitle";
        return scriptSourceChoice.equals(storedChoice);
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
        return project != null ? project : projectRepository.findById(projectId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }
}
