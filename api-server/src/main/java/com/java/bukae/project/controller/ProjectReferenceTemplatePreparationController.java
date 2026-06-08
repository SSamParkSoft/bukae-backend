package com.java.bukae.project.controller;

import com.java.bukae.project.controller.docs.ProjectReferenceTemplatePreparationControllerDocs;
import com.java.bukae.project.dto.request.CreateReferenceTemplatePreparationRequest;
import com.java.bukae.project.dto.response.ReferenceTemplatePreparationResponse;
import com.java.bukae.project.service.ProjectReferenceTemplatePreparationService;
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
@RequestMapping("/api/v1/projects/{projectId}/planning/reference-template/preparations")
@RequiredArgsConstructor
public class ProjectReferenceTemplatePreparationController implements ProjectReferenceTemplatePreparationControllerDocs {

    private final ProjectReferenceTemplatePreparationService preparationService;

    @PostMapping
    @Override
    public ResponseEntity<ReferenceTemplatePreparationResponse> createPreparation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody(required = false) CreateReferenceTemplatePreparationRequest request
    ) {
        CreateReferenceTemplatePreparationRequest resolvedRequest = request != null
                ? request
                : new CreateReferenceTemplatePreparationRequest(null, null);
        return ResponseEntity.ok(preparationService.createPreparation(projectId, principal.getId(), resolvedRequest));
    }

    @GetMapping("/{preparationId}")
    @Override
    public ResponseEntity<ReferenceTemplatePreparationResponse> getPreparation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @PathVariable UUID preparationId
    ) {
        return ResponseEntity.ok(preparationService.getPreparation(projectId, preparationId, principal.getId()));
    }
}
