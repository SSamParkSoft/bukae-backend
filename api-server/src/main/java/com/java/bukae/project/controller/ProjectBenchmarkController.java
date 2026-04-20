package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.request.SubmitReferenceSelectionRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.dto.response.ReferenceSelectionResponse;
import com.java.bukae.project.service.ProjectBenchmarkService;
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
public class ProjectBenchmarkController {

    private final ProjectBenchmarkService projectBenchmarkService;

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
}
