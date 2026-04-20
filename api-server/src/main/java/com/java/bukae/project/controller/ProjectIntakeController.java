package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.SelectCategoryRequest;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.CategorySelectionResponse;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.service.ProjectIntakeService;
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
public class ProjectIntakeController {

    private final ProjectIntakeService projectIntakeService;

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
}
