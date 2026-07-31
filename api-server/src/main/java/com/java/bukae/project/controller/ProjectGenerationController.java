package com.java.bukae.project.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.controller.docs.ProjectGenerationControllerDocs;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.service.ProjectGenerationService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/generations")
@RequiredArgsConstructor
public class ProjectGenerationController implements ProjectGenerationControllerDocs {

    private final ProjectGenerationService projectGenerationService;
    private final ObjectMapper objectMapper;

    @PostMapping
    @Override
    public ResponseEntity<GenerationResponse> createGeneration(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) CreateGenerationRequest request
    ) {
        CreateGenerationRequest resolvedRequest = request != null
                ? request
                : new CreateGenerationRequest(null, null, null, null, null, null, null, null, null, null);
        if (resolvedRequest.isDirectBenchmark()) {
            return ResponseEntity.ok(projectGenerationService.createGeneration(
                    projectId,
                    principal.getId(),
                    resolvedRequest,
                    idempotencyKey
            ));
        }
        return ResponseEntity.ok(projectGenerationService.createGeneration(projectId, principal.getId(), resolvedRequest));
    }

    @GetMapping("/{generationRequestId}")
    @Override
    public ResponseEntity<GenerationResponse> getGeneration(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @PathVariable UUID generationRequestId
    ) {
        return ResponseEntity.ok(projectGenerationService.getGeneration(projectId, generationRequestId, principal.getId()));
    }

    @GetMapping("/{generationRequestId}/artifacts/{artifactType}")
    @Override
    public ResponseEntity<String> getArtifact(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @PathVariable UUID generationRequestId,
            @PathVariable GeneratedArtifactType artifactType
    ) throws JsonProcessingException {
        GeneratedArtifact artifact = projectGenerationService.getArtifact(
                projectId,
                generationRequestId,
                artifactType,
                principal.getId()
        );

        Object content = artifact.getMetadata() != null ? artifact.getMetadata().get("content") : null;
        if (artifactType == GeneratedArtifactType.GUIDE_JSON && content instanceof Map<?, ?>) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(content));
        }

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/markdown; charset=UTF-8"))
                .body(content != null ? content.toString() : "");
    }
}
