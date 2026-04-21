package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectBenchmarkServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;

    @Mock
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @InjectMocks
    private ProjectBenchmarkService projectBenchmarkService;

    @Test
    @DisplayName("벤치마크 제출 시 URL 정규화, 플랫폼 판별, 상태 전이를 함께 처리해야 한다")
    void submitBenchmark_shouldPersistSubmissionAndUpdateProject() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("https://www.youtube.com/shorts/abcd1234?feature=share");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        ArgumentCaptor<ProjectWorkflowSubmitBenchmarkSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitBenchmarkSignal.class);
        verify(temporalWorkflowGateway).submitBenchmark(signalCaptor.capture());

        assertThat(response.platformType()).isEqualTo(BenchmarkPlatformType.YOUTUBE.name());
        assertThat(response.submissionStatus()).isEqualTo("ANALYZING");
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.BENCHMARK_ANALYZING.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.BENCHMARK_ANALYSIS.name());
        assertThat(response.normalizedSourceUrl()).isEqualTo("https://www.youtube.com/shorts/abcd1234?feature=share");
        assertThat(signalCaptor.getValue().platformType()).isEqualTo(BenchmarkPlatformType.YOUTUBE.name());
    }

    @Test
    @DisplayName("fixture 벤치마크 제출 시 정식 submission으로 저장하고 FIXTURE 플랫폼으로 처리해야 한다")
    void submitBenchmark_shouldAcceptFixtureSource() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("fixture://product-hook-proof-fastcut");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        ArgumentCaptor<ProjectWorkflowSubmitBenchmarkSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitBenchmarkSignal.class);
        verify(temporalWorkflowGateway).submitBenchmark(signalCaptor.capture());

        assertThat(response.platformType()).isEqualTo(BenchmarkPlatformType.FIXTURE.name());
        assertThat(response.normalizedSourceUrl()).isEqualTo("fixture://product-hook-proof-fastcut");
        assertThat(signalCaptor.getValue().platformType()).isEqualTo(BenchmarkPlatformType.FIXTURE.name());
        assertThat(signalCaptor.getValue().normalizedSourceUrl()).isEqualTo("fixture://product-hook-proof-fastcut");
    }

    @Test
    @DisplayName("허용되지 않은 fixture id는 제출 단계에서 차단해야 한다")
    void submitBenchmark_shouldRejectUnknownFixtureSource() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectBenchmarkService.submitBenchmark(
                project.getProjectId(),
                userId,
                new SubmitBenchmarkRequest("fixture://unknown-fixture")
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("알 수 없는 benchmark fixture입니다.");
    }

    @Test
    @DisplayName("분석 조회는 분석이 없으면 pending 응답을 반환해야 한다")
    void getBenchmarkAnalysis_shouldReturnPendingWhenAnalysisMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);

        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.instagram.com/reel/abc",
                "https://www.instagram.com/reel/abc",
                BenchmarkPlatformType.INSTAGRAM
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.empty());

        BenchmarkAnalysisResponse response = projectBenchmarkService.getBenchmarkAnalysis(project.getProjectId(), userId);

        assertThat(response.analysisStatus()).isEqualTo("PENDING");
        assertThat(response.readyForCategorySelection()).isFalse();
    }

    private void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
