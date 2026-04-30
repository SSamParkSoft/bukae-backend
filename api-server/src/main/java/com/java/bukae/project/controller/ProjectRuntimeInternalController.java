package com.java.bukae.project.controller;

import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/internal/project-runtime")
public class ProjectRuntimeInternalController {

    private static final String INTERNAL_TOKEN_HEADER = "X-Bukae-Internal-Token";

    private final ProjectRuntimeInternalService projectRuntimeInternalService;

    @Value("${app.internal.worker-progress-token:}")
    private String workerProgressToken;

    @PostMapping("/projects/{projectId}/benchmark-submissions/{benchmarkSubmissionId}/progress")
    public ResponseEntity<Void> updateBenchmarkProgress(
            @PathVariable UUID projectId,
            @PathVariable UUID benchmarkSubmissionId,
            @RequestHeader(name = INTERNAL_TOKEN_HEADER, required = false) String token,
            @RequestBody(required = false) Map<String, Object> progressDetail
    ) {
        ResponseEntity<Void> rejected = rejectInvalidInternalToken(token);
        if (rejected != null) {
            return rejected;
        }
        projectRuntimeInternalService.updateBenchmarkProgress(projectId, benchmarkSubmissionId, progressDetail);
        log.info(
                "internal benchmark progress 업데이트 완료: project_id={} benchmark_submission_id={} stage={} percent={}",
                projectId,
                benchmarkSubmissionId,
                progressDetail == null ? "" : progressDetail.get("stage"),
                progressDetail == null ? "" : progressDetail.get("percent")
        );
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<Void> rejectInvalidInternalToken(String token) {
        if (!StringUtils.hasText(workerProgressToken)) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (!workerProgressToken.equals(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return null;
    }
}
