package com.java.bukae.project.integration;

import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.service.ProjectService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "app.temporal.outbox.enabled=true",
        "spring.task.scheduling.enabled=false"
})
class ProjectCreateAfterCommitDispatchIntegrationTest {

    @Autowired
    private ProjectService projectService;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private ProjectWorkflowOutboxRepository outboxRepository;

    @MockitoBean
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @MockitoBean
    private AccountLifecycleFence accountLifecycleFence;

    @MockitoBean
    private PlanAccessService planAccessService;

    @Test
    @DisplayName("프로젝트 생성 커밋 후 outbox 즉시 dispatch는 새 트랜잭션에서 실행되어야 한다")
    void createProject_shouldDispatchOutboxAfterCommitInNewTransaction() {
        UUID userId = UUID.randomUUID();
        given(temporalWorkflowGateway.startProjectWorkflow(any(ProjectWorkflowStartRequest.class)))
                .willAnswer(invocation -> {
                    ProjectWorkflowStartRequest request = invocation.getArgument(0);
                    return ProjectWorkflowStartResult.started("project-" + request.projectId(), "run-after-commit");
                });

        ProjectDetailResponse created = projectService.createProject(
                userId,
                new ProjectCreateRequest("afterCommit 검증", null)
        );

        assertThatCode(() -> {
            TestTransaction.flagForCommit();
            TestTransaction.end();
        }).doesNotThrowAnyException();

        verify(temporalWorkflowGateway).startProjectWorkflow(any(ProjectWorkflowStartRequest.class));
        assertThat(outboxRepository.findAll())
                .singleElement()
                .extracting("status")
                .isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHED);
        assertThat(projectRepository.findById(created.projectId()).orElseThrow().getActiveRunId())
                .isEqualTo("run-after-commit");
    }
}
