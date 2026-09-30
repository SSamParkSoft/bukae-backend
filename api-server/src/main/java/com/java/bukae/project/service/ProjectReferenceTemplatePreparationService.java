package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.CreateReferenceTemplatePreparationRequest;
import com.java.bukae.project.dto.response.ReferenceTemplatePreparationResponse;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectReferenceTemplatePreparationService {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionGuard projectRetentionGuard;
    private final ReferenceTemplatePreparationRepository preparationRepository;

    @Transactional
    public ReferenceTemplatePreparationResponse createPreparation(
            UUID projectId,
            UUID userId,
            CreateReferenceTemplatePreparationRequest request
    ) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    public ReferenceTemplatePreparationResponse getPreparation(UUID projectId, UUID preparationId, UUID userId) {
        findOwnedProjectOrThrow(projectId, userId);
        ReferenceTemplatePreparation preparation = preparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "레퍼런스 템플릿 준비 요청을 찾을 수 없습니다."));
        return ReferenceTemplatePreparationResponse.from(preparation);
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
        return project != null ? project : projectRepository.findById(projectId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }
}
