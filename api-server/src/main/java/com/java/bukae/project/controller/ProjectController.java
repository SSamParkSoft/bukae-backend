package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ProjectHistoryPageResponse;
import com.java.bukae.project.dto.response.ProjectTimelineEventResponse;
import com.java.bukae.project.service.ProjectHistoryService;
import com.java.bukae.project.service.ProjectService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;
    private final ProjectHistoryService projectHistoryService;

    @PostMapping
    public ResponseEntity<ProjectDetailResponse> createProject(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ProjectCreateRequest request
    ) {
        log.info("프로젝트 생성 요청: user_id={}", principal.getId());
        ProjectDetailResponse response = projectService.createProject(principal.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{projectId}")
    public ResponseEntity<ProjectDetailResponse> getProject(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        ProjectDetailResponse response = projectService.getProject(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/history")
    public ResponseEntity<ProjectHistoryPageResponse> getCompletedHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) ProjectHistoryPlatform platform,
            @RequestParam(defaultValue = "NEWEST") ProjectHistorySort sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size
    ) {
        return ResponseEntity.ok(projectHistoryService.getCompletedHistory(principal.getId(), platform, sort, page, size));
    }

    @GetMapping("/{projectId}/timeline")
    public ResponseEntity<List<ProjectTimelineEventResponse>> getProjectTimeline(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        List<ProjectTimelineEventResponse> response = projectService.getTimeline(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{projectId}/cancel")
    public ResponseEntity<ProjectDetailResponse> cancelProject(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        log.info("프로젝트 취소 요청: user_id={}, project_id={}", principal.getId(), projectId);
        ProjectDetailResponse response = projectService.cancelProject(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }
}
