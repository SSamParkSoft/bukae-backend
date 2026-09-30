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
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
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

    @Autowired private org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired private com.java.bukae.project.repository.GenerationRequestRepository generations;
    @Autowired private com.java.bukae.project.repository.ReferenceTemplatePreparationRepository preparations;

    @Test
    void retiredCreationEndpointsReturnStandard410BeforeAdmissionOrMutation() throws Exception {
        UUID userId = UUID.randomUUID(), projectId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(userId, "retirement@test.com", java.util.List.of());
        long projectCount = projectRepository.count(), outboxCount = outboxRepository.count();
        long generationCount = generations.count(), preparationCount = preparations.count();
        for (String path : java.util.List.of("/api/v1/projects",
                "/api/v1/projects/" + projectId + "/generations",
                "/api/v1/projects/" + projectId + "/planning/reference-template/preparations")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}")
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(
                            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isGone())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("PROJECT_EXECUTION_RETIRED"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value(410));
        }
        assertThat(projectRepository.count()).isEqualTo(projectCount);
        assertThat(outboxRepository.count()).isEqualTo(outboxCount);
        assertThat(generations.count()).isEqualTo(generationCount);
        assertThat(preparations.count()).isEqualTo(preparationCount);
        org.mockito.Mockito.verifyNoInteractions(planAccessService, accountLifecycleFence, temporalWorkflowGateway);
    }
}
