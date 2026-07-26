package com.java.bukae.project.service;

import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.RequestBriefRevisionRequest;
import com.java.bukae.project.dto.response.BriefDetailResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.BriefView;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectBriefServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectRetentionGuard projectRetentionGuard;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private PlanningSessionRepository planningSessionRepository;
    @Mock
    private PlanningMessageRepository planningMessageRepository;
    @Mock
    private BriefVersionRepository briefVersionRepository;
    @Mock
    private BriefViewRepository briefViewRepository;
    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;
    @Mock
    private ProductEventRecorder productEventRecorder;
    @Mock
    private ProjectCommandReservationService commandReservationService;

    @InjectMocks
    private ProjectBriefService projectBriefService;

    @Test
    @DisplayName("브리프 승인 시 프로젝트는 generation 단계로 전이되고 approval signal을 발행해야 한다")
    void approveBrief_shouldAdvanceProjectAndSignalTemporal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_REVIEW_READY, ProjectCurrentStep.BRIEF_REVIEW);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(briefVersionRepository.findByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(List.of(fixture.briefVersion));
        given(briefVersionRepository.save(any(BriefVersion.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                fixture.planningSession.getPlanningSessionId(),
                fixture.project.getProjectId()
        ))
                .willReturn(Optional.of(fixture.planningSession));
        given(planningSessionRepository.save(any(PlanningSession.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(briefViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(BriefView.create(fixture.project.getProjectId())));
        given(briefViewRepository.save(any(BriefView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        BriefDetailResponse response = projectBriefService.approveBrief(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                fixture.userId
        );

        ArgumentCaptor<ProjectWorkflowApproveBriefSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowApproveBriefSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.status()).isEqualTo(BriefStatus.APPROVED.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.BRIEF_APPROVED.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.GENERATION.name());
        assertThat(signalCaptor.getValue().briefVersionId()).isEqualTo(fixture.briefVersion.getBriefVersionId());
    }

    @Test
    @DisplayName("이미 승인 처리 중인 동일 브리프 승인 재요청은 signal을 다시 보내지 않아야 한다")
    void approveBrief_shouldReturnCurrentBriefForDuplicateApprovedRequest() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());
        fixture.briefVersion.markApproved(fixture.userId);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));

        BriefDetailResponse response = projectBriefService.approveBrief(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                fixture.userId
        );

        assertThat(response.status()).isEqualTo(BriefStatus.APPROVED.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.BRIEF_APPROVED.name());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowApproveBriefSignal.class));
    }

    @Test
    @DisplayName("브리프 수정 요청 시 planning 단계로 되돌리고 revision signal을 발행해야 한다")
    void requestRevision_shouldMoveBackToPlanningAndSignalTemporal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_REVIEW_READY, ProjectCurrentStep.BRIEF_REVIEW);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                fixture.planningSession.getPlanningSessionId(),
                fixture.project.getProjectId()
        ))
                .willReturn(Optional.of(fixture.planningSession));
        given(planningSessionRepository.save(any(PlanningSession.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        BriefDetailResponse response = projectBriefService.requestRevision(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                fixture.userId,
                new RequestBriefRevisionRequest("CTA를 더 직접적으로 바꿔줘")
        );

        ArgumentCaptor<ProjectWorkflowRequestBriefRevisionSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowRequestBriefRevisionSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.briefVersionId()).isEqualTo(fixture.briefVersion.getBriefVersionId());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        assertThat(signalCaptor.getValue().planningSessionId())
                .isEqualTo(fixture.planningSession.getPlanningSessionId());
        assertThat(signalCaptor.getValue().attemptId()).isEqualTo(fixture.planningSession.getActiveAttemptId());
        assertThat(signalCaptor.getValue().revisionNote()).isEqualTo("CTA를 더 직접적으로 바꿔줘");
    }

    @Test
    @DisplayName("진행 중인 동일 브리프 수정 재요청은 새 메시지와 signal을 만들지 않아야 한다")
    void requestRevision_shouldReturnCurrentBriefForDuplicateInFlightRevision() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        fixture.planningSession.startAttempt(UUID.randomUUID(), PlanningStatus.DRAFTING, "revise", "브리프 수정 요청을 반영 중입니다.");
        PlanningMessage existingMessage = PlanningMessage.create(
                fixture.planningSession.getPlanningSessionId(),
                fixture.project.getProjectId(),
                "user",
                "revision_note",
                "CTA를 더 직접적으로 바꿔줘",
                null
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                fixture.planningSession.getPlanningSessionId(),
                fixture.project.getProjectId()
        ))
                .willReturn(Optional.of(fixture.planningSession));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(fixture.planningSession.getPlanningSessionId()))
                .willReturn(List.of(existingMessage));

        BriefDetailResponse response = projectBriefService.requestRevision(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                fixture.userId,
                new RequestBriefRevisionRequest("CTA를 더 직접적으로 바꿔줘")
        );

        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        verify(planningMessageRepository, never()).save(any(PlanningMessage.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowRequestBriefRevisionSignal.class));
    }

    private static class Fixture {
        private UUID userId;
        private Project project;
        private PlanningSession planningSession;
        private BriefVersion briefVersion;

        private static Fixture create() {
            Fixture fixture = new Fixture();
            fixture.userId = UUID.randomUUID();
            fixture.project = Project.create(fixture.userId, "테스트");
            fixture.planningSession = PlanningSession.create(fixture.project.getProjectId(), "initial");
            fixture.planningSession.updateStatus(PlanningStatus.READY_FOR_APPROVAL);
            fixture.briefVersion = BriefVersion.create(
                    fixture.project.getProjectId(),
                    fixture.planningSession.getPlanningSessionId(),
                    1,
                    BriefStatus.REVIEW_READY,
                    "temporal_planning",
                    "테스트 브리프",
                    Map.of(
                            "target_audience", "20~30대 1인가구",
                            "hook_direction", "문제 제기형",
                            "cta_direction", "상세페이지 클릭 유도"
                    ),
                    Map.of("keep_rules", List.of("빠른 템포 유지")),
                    Map.of("risk_items", List.of()),
                    "planning 요약"
            );
            setAuditFields(fixture.briefVersion);
            return fixture;
        }
    }

    private static void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
