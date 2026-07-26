package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ProjectTimelineEventResponse;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.inOrder;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {

    @Mock
    private ProjectRepository projectRepository;

    @Mock
    private ProjectViewRepository projectViewRepository;

    @Mock
    private ProjectEventRepository projectEventRepository;

    @Mock
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;

    @Mock
    private GenerationViewRepository generationViewRepository;

    @Mock
    private ProductEventRecorder productEventRecorder;
    @Mock private GenerationRequestRepository generationRequestRepository;
    @Mock private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock private CreditService creditService;
    @Mock private AccountLifecycleFence lifecycleFence;
    @Mock private ProjectRetentionGuard projectRetentionGuard;

    private TemporalWorkflowProperties temporalWorkflowProperties;

    private ProjectResponseAssembler projectResponseAssembler;

    private ProjectService projectService;

    @BeforeEach
    void setUp() {
        temporalWorkflowProperties = new TemporalWorkflowProperties();
        projectResponseAssembler = new ProjectResponseAssembler(generationViewRepository);
        projectService = new ProjectService(
                projectRepository,
                projectRetentionGuard,
                projectViewRepository,
                projectEventRepository,
                projectWorkflowOutboxService,
                temporalWorkflowProperties,
                temporalWorkflowGateway,
                projectResponseAssembler,
                productEventRecorder,
                generationRequestRepository,
                benchmarkSubmissionRepository,
                creditService,
                lifecycleFence
        );
    }

    @Test
    @DisplayName("프로젝트 생성 시 project, projection, audit event를 함께 기록해야 한다")
    void createProject_shouldPersistProjectProjectionAndEvent() {
        UUID userId = UUID.randomUUID();
        ProjectCreateRequest request = new ProjectCreateRequest(null, "상품홍보 MVP 검증");

        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any(ProjectEvent.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectWorkflowOutboxService.enqueue(any(ProjectWorkflowStartRequest.class)))
                .willReturn(UUID.randomUUID());

        ProjectDetailResponse response = projectService.createProject(userId, request);

        ArgumentCaptor<ProjectEvent> eventCaptor = ArgumentCaptor.forClass(ProjectEvent.class);
        ArgumentCaptor<ProjectWorkflowStartRequest> workflowStartCaptor = ArgumentCaptor.forClass(ProjectWorkflowStartRequest.class);
        verify(projectEventRepository).save(eventCaptor.capture());
        verify(projectWorkflowOutboxService).enqueue(workflowStartCaptor.capture());
        InOrder lockOrder = inOrder(lifecycleFence, projectRepository);
        lockOrder.verify(lifecycleFence).lockActive(userId);
        lockOrder.verify(projectRepository).save(any(Project.class));

        assertThat(response.projectId()).isNotNull();
        assertThat(response.status()).isEqualTo(ProjectStatus.CREATED.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PROJECT_CREATED.name());
        assertThat(response.title()).isEqualTo("새 프로젝트");
        assertThat(response.activeWorkflowId()).isEqualTo("project-" + response.projectId());
        assertThat(response.activeRunId()).isNull();
        assertThat(workflowStartCaptor.getValue().projectId()).isEqualTo(response.projectId());
        assertThat(workflowStartCaptor.getValue().userId()).isEqualTo(userId);
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(ProjectEventType.PROJECT_CREATED);
        assertThat(eventCaptor.getValue().getPayload()).containsEntry("memo", "상품홍보 MVP 검증");
        assertThat(eventCaptor.getValue().getPayload()).containsEntry("activeWorkflowId", "project-" + response.projectId());
    }

    @Test
    @DisplayName("타인 프로젝트 조회는 존재 여부를 숨긴 404를 반환해야 한다")
    void getProject_shouldThrowWhenUserDoesNotOwnProject() {
        UUID ownerId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        Project project = Project.create(ownerId, "테스트 프로젝트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectService.getProject(project.getProjectId(), requesterId))
                .isInstanceOf(BusinessException.class)
                .hasMessage("프로젝트를 찾을 수 없습니다.");
    }

    @Test
    @DisplayName("타임라인 조회는 최신 이벤트 순서대로 반환해야 한다")
    void getTimeline_shouldReturnMappedEvents() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트 프로젝트");

        ProjectEvent latestEvent = ProjectEvent.create(
                project.getProjectId(),
                ProjectEventType.BRIEF_APPROVED,
                "브리프가 승인되었습니다.",
                Map.of("briefVersionId", UUID.randomUUID().toString())
        );
        ProjectEvent olderEvent = ProjectEvent.create(
                project.getProjectId(),
                ProjectEventType.PROJECT_CREATED,
                "프로젝트가 생성되었습니다.",
                Map.of("title", "테스트 프로젝트")
        );
        setEventFields(latestEvent, 2L, LocalDateTime.now());
        setEventFields(olderEvent, 1L, LocalDateTime.now().minusMinutes(3));

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(projectEventRepository.findByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(List.of(latestEvent, olderEvent));

        List<ProjectTimelineEventResponse> timeline = projectService.getTimeline(project.getProjectId(), userId);

        assertThat(timeline).hasSize(2);
        assertThat(timeline.get(0).eventType()).isEqualTo(ProjectEventType.BRIEF_APPROVED.name());
        assertThat(timeline.get(1).eventType()).isEqualTo(ProjectEventType.PROJECT_CREATED.name());
    }

    @Test
    @DisplayName("진행 중 프로젝트 취소 시 상태와 이벤트를 함께 갱신해야 한다")
    void cancelProject_shouldMarkCancelledAndRecordEvent() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "진행 중 프로젝트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);

        ProjectView projectView = ProjectView.from(project);

        given(projectRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(projectView));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any(ProjectEvent.class))).willAnswer(invocation -> invocation.getArgument(0));

        ProjectDetailResponse response = projectService.cancelProject(project.getProjectId(), userId);

        ArgumentCaptor<ProjectEvent> eventCaptor = ArgumentCaptor.forClass(ProjectEvent.class);
        InOrder lockOrder = inOrder(lifecycleFence, projectRepository);
        lockOrder.verify(lifecycleFence).lockActive(userId);
        lockOrder.verify(projectRepository).findByIdForUpdate(project.getProjectId());
        verify(temporalWorkflowGateway).cancelProject(project.getProjectId());
        verify(projectEventRepository).save(eventCaptor.capture());

        assertThat(response.status()).isEqualTo(ProjectStatus.CANCELLED.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.BENCHMARK_ANALYSIS.name());
        assertThat(response.lastErrorCode()).isEqualTo("PROJECT_CANCELLED");
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(ProjectEventType.PROJECT_CANCELLED);
        assertThat(eventCaptor.getValue().getPayload()).containsEntry("cancelledBy", userId.toString());
    }

    @Test
    @DisplayName("프로젝트 취소는 진행 중 generation 예약을 반환하고 request를 취소 상태로 고정해야 한다")
    void cancelProject_shouldReleaseActiveGenerationReservation() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "생성 중 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        ProjectView projectView = ProjectView.from(project);
        GenerationRequest request = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "standard", 1, "v1", "default");
        request.updateStatus(GenerationStatus.PREPARING);

        given(projectRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(projectView));
        given(generationRequestRepository.findLatestByProjectIdForUpdate(project.getProjectId()))
                .willReturn(Optional.of(request));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        projectService.cancelProject(project.getProjectId(), userId);

        verify(creditService).refundCredit(request.getGenerationRequestId());
        assertThat(request.getStatus()).isEqualTo(GenerationStatus.CANCELLED);
    }

    @Test
    @DisplayName("프로젝트 취소는 진행 중 benchmark 예약도 멱등 반환해야 한다")
    void cancelProject_shouldReleaseActiveBenchmarkReservation() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "분석 중 프로젝트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        ProjectView projectView = ProjectView.from(project);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(), "https://youtu.be/demo", "https://youtu.be/demo", BenchmarkPlatformType.YOUTUBE);

        given(projectRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(projectView));
        given(benchmarkSubmissionRepository.findLatestByProjectIdForUpdate(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        projectService.cancelProject(project.getProjectId(), userId);

        verify(creditService).refundCredit(submission.getBenchmarkSubmissionId());
    }

    private void setAuditFields(Project project) {
        org.springframework.test.util.ReflectionTestUtils.setField(project, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(project, "updatedAt", LocalDateTime.now());
    }

    private void setEventFields(ProjectEvent event, Long eventId, LocalDateTime createdAt) {
        org.springframework.test.util.ReflectionTestUtils.setField(event, "projectEventId", eventId);
        org.springframework.test.util.ReflectionTestUtils.setField(event, "createdAt", createdAt);
    }
}
