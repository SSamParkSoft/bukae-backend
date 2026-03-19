package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.RequestPlanningRefreshRequest;
import com.java.bukae.project.dto.request.SelectCategoryRequest;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.request.SubmitReferenceSelectionRequest;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.dto.response.CategorySelectionResponse;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.project.dto.response.ReferenceSelectionResponse;
import com.java.bukae.project.service.ProjectBenchmarkService;
import com.java.bukae.project.service.ProjectIntakeService;
import com.java.bukae.project.service.ProjectPlanningService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class ProjectWorkflowController {

    private final ProjectBenchmarkService projectBenchmarkService;
    private final ProjectIntakeService projectIntakeService;
    private final ProjectPlanningService projectPlanningService;

    @PostMapping("/benchmark")
    public ResponseEntity<BenchmarkSubmissionResponse> submitBenchmark(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody SubmitBenchmarkRequest request
    ) {
        log.info("벤치마크 제출 요청: project_id={}, user_id={}", projectId, principal.getId());
        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/benchmark-analysis")
    public ResponseEntity<BenchmarkAnalysisResponse> getBenchmarkAnalysis(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        BenchmarkAnalysisResponse response = projectBenchmarkService.getBenchmarkAnalysis(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/reference-selection")
    public ResponseEntity<ReferenceSelectionResponse> submitReferenceSelection(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody SubmitReferenceSelectionRequest request
    ) {
        ReferenceSelectionResponse response = projectBenchmarkService.submitReferenceSelection(
                projectId,
                principal.getId(),
                request
        );
        return ResponseEntity.ok(response);
    }

    @PostMapping("/category")
    public ResponseEntity<CategorySelectionResponse> selectCategory(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody SelectCategoryRequest request
    ) {
        CategorySelectionResponse response = projectIntakeService.selectCategory(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/intake")
    public ResponseEntity<IntakeResponse> submitIntake(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody SubmitIntakeRequest request
    ) {
        IntakeResponse response = projectIntakeService.submitIntake(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/intake")
    public ResponseEntity<IntakeResponse> getLatestIntake(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        IntakeResponse response = projectIntakeService.getLatestIntake(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/planning")
    public ResponseEntity<PlanningResponse> getPlanning(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        PlanningResponse response = projectPlanningService.getPlanning(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/planning/messages")
    public ResponseEntity<PlanningResponse> submitPlanningMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody SubmitPlanningMessageRequest request
    ) {
        PlanningResponse response = projectPlanningService.submitPlanningMessage(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/planning/refresh-options")
    public ResponseEntity<PlanningResponse> refreshPlanningOptions(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody RequestPlanningRefreshRequest request
    ) {
        PlanningResponse response = projectPlanningService.refreshPlanningOptions(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }
}
