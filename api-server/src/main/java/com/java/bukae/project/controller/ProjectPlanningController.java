package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.RequestPlanningRefreshRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.project.controller.docs.ProjectPlanningControllerDocs;
import com.java.bukae.project.service.ProjectPlanningService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class ProjectPlanningController implements ProjectPlanningControllerDocs {

    private final ProjectPlanningService projectPlanningService;

    @GetMapping("/planning")
    @Override
    public ResponseEntity<PlanningResponse> getPlanning(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        PlanningResponse response = projectPlanningService.getPlanning(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/planning/messages")
    @Override
    public ResponseEntity<PlanningResponse> submitPlanningMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody SubmitPlanningMessageRequest request
    ) {
        PlanningResponse response = projectPlanningService.submitPlanningMessage(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/planning/refresh-options")
    @Override
    public ResponseEntity<PlanningResponse> refreshPlanningOptions(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody RequestPlanningRefreshRequest request
    ) {
        PlanningResponse response = projectPlanningService.refreshPlanningOptions(projectId, principal.getId(), request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/planning/retry")
    @Override
    public ResponseEntity<PlanningResponse> retryPlanning(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        PlanningResponse response = projectPlanningService.retryPlanning(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }
}
