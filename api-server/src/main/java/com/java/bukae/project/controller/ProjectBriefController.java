package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.RequestBriefRevisionRequest;
import com.java.bukae.project.dto.response.BriefDetailResponse;
import com.java.bukae.project.dto.response.BriefSummaryResponse;
import com.java.bukae.project.controller.docs.ProjectBriefControllerDocs;
import com.java.bukae.project.service.ProjectBriefService;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/briefs")
@RequiredArgsConstructor
public class ProjectBriefController implements ProjectBriefControllerDocs {

    private final ProjectBriefService projectBriefService;

    @GetMapping
    @Override
    public ResponseEntity<List<BriefSummaryResponse>> getBriefs(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        return ResponseEntity.ok(projectBriefService.getBriefs(projectId, principal.getId()));
    }

    @GetMapping("/{briefVersionId}")
    @Override
    public ResponseEntity<BriefDetailResponse> getBrief(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @PathVariable UUID briefVersionId
    ) {
        return ResponseEntity.ok(projectBriefService.getBrief(projectId, briefVersionId, principal.getId()));
    }

    @PostMapping("/{briefVersionId}/approve")
    @Override
    public ResponseEntity<BriefDetailResponse> approveBrief(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @PathVariable UUID briefVersionId
    ) {
        return ResponseEntity.ok(projectBriefService.approveBrief(projectId, briefVersionId, principal.getId()));
    }

    @PostMapping("/{briefVersionId}/revise")
    @Override
    public ResponseEntity<BriefDetailResponse> requestRevision(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @PathVariable UUID briefVersionId,
            @Valid @RequestBody RequestBriefRevisionRequest request
    ) {
        return ResponseEntity.ok(projectBriefService.requestRevision(projectId, briefVersionId, principal.getId(), request));
    }
}
