package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.RequestBriefRevisionRequest;
import com.java.bukae.project.dto.response.BriefDetailResponse;
import com.java.bukae.project.dto.response.BriefSummaryResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.BriefView;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.BriefViewRepository;
import com.java.bukae.project.repository.PlanningMessageRepository;
import com.java.bukae.project.repository.PlanningSessionRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectBriefService {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionGuard projectRetentionGuard;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final PlanningSessionRepository planningSessionRepository;
    private final PlanningMessageRepository planningMessageRepository;
    private final BriefVersionRepository briefVersionRepository;
    private final BriefViewRepository briefViewRepository;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final ProductEventRecorder productEventRecorder;
    private final ProjectCommandReservationService commandReservationService;

    public List<BriefSummaryResponse> getBriefs(UUID projectId, UUID userId) {
        findOwnedProjectOrThrow(projectId, userId);
        return briefVersionRepository.findByProjectIdOrderByVersionNoDesc(projectId)
                .stream()
                .map(BriefSummaryResponse::from)
                .toList();
    }

    public BriefDetailResponse getBrief(UUID projectId, UUID briefVersionId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        BriefVersion briefVersion = findBriefOrThrow(projectId, briefVersionId);
        return BriefDetailResponse.from(briefVersion, project.getStatus().name(), project.getCurrentStep().name());
    }

    @Transactional
    public BriefDetailResponse approveBrief(UUID projectId, UUID briefVersionId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        BriefVersion briefVersion = findBriefOrThrow(projectId, briefVersionId);

        if (briefVersion.getStatus() == BriefStatus.APPROVED
                && briefVersionId.equals(project.getActiveBriefVersionId())) {
            log.info("브리프 승인 중복 요청 무시: project_id={}, brief_version_id={}", projectId, briefVersionId);
            return BriefDetailResponse.from(briefVersion, project.getStatus().name(), project.getCurrentStep().name());
        }

        if (briefVersion.getStatus() != BriefStatus.REVIEW_READY) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "review_ready 상태의 브리프만 승인할 수 있습니다.");
        }
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                "approve_brief",
                Map.of("briefVersionId", briefVersionId.toString())
        );

        List<BriefVersion> allBriefs = briefVersionRepository.findByProjectIdOrderByVersionNoDesc(projectId);
        for (BriefVersion candidate : allBriefs) {
            if (candidate.getBriefVersionId().equals(briefVersion.getBriefVersionId())) {
                continue;
            }
            if (candidate.getStatus() == BriefStatus.APPROVED || candidate.getStatus() == BriefStatus.REVIEW_READY) {
                candidate.markSuperseded(briefVersion.getBriefVersionId());
                briefVersionRepository.save(candidate);
            }
        }

        briefVersion.markApproved(userId);
        briefVersionRepository.save(briefVersion);

        if (briefVersion.getPlanningSessionId() != null) {
            planningSessionRepository.findByPlanningSessionIdAndProjectId(
                    briefVersion.getPlanningSessionId(),
                    projectId
            ).ifPresent(session -> {
                session.updateStatus(PlanningStatus.APPROVED);
                session.updateSummary("브리프가 승인되었습니다. 생성 단계로 이동할 수 있습니다.");
                planningSessionRepository.save(session);
            });
        }

        project.updateActiveBriefVersion(briefVersion.getBriefVersionId());
        project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        projectRepository.save(project);

        BriefView briefView = briefViewRepository.findById(projectId)
                .orElseGet(() -> BriefView.create(projectId));
        briefView.update(briefVersion);
        briefViewRepository.save(briefView);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(BriefStatus.APPROVED, null, briefVersion.getPlanningSummary());
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.BRIEF_APPROVED,
                "브리프가 승인되었습니다.",
                Map.of(
                        "briefVersionId", briefVersionId.toString(),
                        "approvedBy", userId.toString()
                )
        ));
        productEventRecorder.recordProjectEvent(
                "brief:approve",
                userId,
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "brief_version_id", briefVersionId.toString(),
                        "version_no", briefVersion.getVersionNo()
                )
        );

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowApproveBriefSignal(
                projectId,
                briefVersionId,
                userId
        ));

        log.info("브리프 승인 완료: project_id={}, brief_version_id={}, approved_by={}",
                projectId, briefVersionId, userId);

        return BriefDetailResponse.from(briefVersion, project.getStatus().name(), project.getCurrentStep().name());
    }

    @Transactional
    public BriefDetailResponse requestRevision(
            UUID projectId,
            UUID briefVersionId,
            UUID userId,
            RequestBriefRevisionRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        BriefVersion sourceBrief = findBriefOrThrow(projectId, briefVersionId);

        if (project.getStatus() == ProjectStatus.GENERATION_IN_PROGRESS) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "생성 중에는 브리프 수정을 요청할 수 없습니다.");
        }

        PlanningSession session = resolvePlanningSession(projectId, sourceBrief.getPlanningSessionId());
        String revisionNote = request.revisionNote().trim();
        if (isDuplicateInFlightRevision(project, session, revisionNote)) {
            log.info("브리프 수정 in-flight 중복 요청 무시: project_id={} planning_session_id={} source_brief_version_id={}",
                    projectId, session.getPlanningSessionId(), briefVersionId);
            return BriefDetailResponse.from(sourceBrief, project.getStatus().name(), project.getCurrentStep().name());
        }
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                "request_brief_revision",
                Map.of(
                        "planningSessionId", session.getPlanningSessionId().toString(),
                        "briefVersionId", briefVersionId.toString(),
                        "revisionNote", revisionNote
                )
        );

        UUID attemptId = UUID.randomUUID();
        session.incrementTurnCount();
        String assistantSummary = "브리프 수정 요청을 반영 중입니다.";
        session.startAttempt(attemptId, PlanningStatus.DRAFTING, "revise", assistantSummary);
        planningSessionRepository.save(session);

        planningMessageRepository.save(PlanningMessage.create(
                session.getPlanningSessionId(),
                projectId,
                "user",
                "revision_note",
                revisionNote,
                null
        ));

        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, assistantSummary);
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.BRIEF_REVISION_REQUESTED,
                "브리프 수정 요청이 반영되었습니다.",
                Map.of(
                        "sourceBriefVersionId", briefVersionId.toString(),
                        "revisionNote", revisionNote
                )
        ));
        productEventRecorder.recordProjectEvent(
                "brief:revision_request",
                userId,
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "source_brief_version_id", briefVersionId.toString(),
                        "revision_note_length", revisionNote.length()
                )
        );

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowRequestBriefRevisionSignal(
                projectId,
                session.getPlanningSessionId(),
                attemptId,
                briefVersionId,
                revisionNote
        ));

        log.info("브리프 수정 요청 큐잉 완료: project_id={}, source_brief_version_id={}",
                projectId, briefVersionId);

        return BriefDetailResponse.from(sourceBrief, project.getStatus().name(), project.getCurrentStep().name());
    }

    private boolean isDuplicateInFlightRevision(Project project, PlanningSession session, String revisionNote) {
        if (project.getStatus() != ProjectStatus.PLANNING_IN_PROGRESS
                || project.getCurrentStep() != ProjectCurrentStep.PLANNING
                || session.getStatus() != PlanningStatus.DRAFTING
                || !"revise".equalsIgnoreCase(session.getPlanningMode())) {
            return false;
        }
        return planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId())
                .stream()
                .reduce((first, second) -> second)
                .filter(latest -> Objects.equals(latest.getMessageType(), "revision_note")
                        && Objects.equals(latest.getContent(), revisionNote))
                .isPresent();
    }

    private PlanningSession resolvePlanningSession(UUID projectId, UUID planningSessionId) {
        if (planningSessionId != null) {
            return planningSessionRepository.findByPlanningSessionIdAndProjectId(planningSessionId, projectId)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.INVALID_INPUT_VALUE,
                            "브리프의 planning session이 프로젝트에 속하지 않습니다."
                    ));
        }
        return planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseGet(() -> planningSessionRepository.save(PlanningSession.create(projectId, "revise")));
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
        return project != null ? project : projectRepository.findById(projectId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }

    private BriefVersion findBriefOrThrow(UUID projectId, UUID briefVersionId) {
        return briefVersionRepository.findByBriefVersionIdAndProjectId(briefVersionId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "브리프 버전을 찾을 수 없습니다."));
    }
}
