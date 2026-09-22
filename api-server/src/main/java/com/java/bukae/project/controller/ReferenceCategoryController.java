package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.CreateReferenceCategoryRequest;
import com.java.bukae.project.dto.response.ReferenceCategoryResponse;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reference-categories")
@RequiredArgsConstructor
public class ReferenceCategoryController {

    private final ReferenceIntelligenceService referenceIntelligenceService;

    @GetMapping
    public ResponseEntity<List<ReferenceCategoryResponse>> list(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(referenceIntelligenceService.listCategories(principal.getId()));
    }

    @PostMapping
    public ResponseEntity<ReferenceCategoryResponse> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateReferenceCategoryRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(referenceIntelligenceService.createCategory(principal.getId(), request));
    }

    @PatchMapping("/{categoryId}")
    public ResponseEntity<ReferenceCategoryResponse> update(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID categoryId,
            @Valid @RequestBody CreateReferenceCategoryRequest request
    ) {
        return ResponseEntity.ok(referenceIntelligenceService.updateCategory(principal.getId(), categoryId, request));
    }

    @DeleteMapping("/{categoryId}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID categoryId
    ) {
        referenceIntelligenceService.deleteCategory(principal.getId(), categoryId);
        return ResponseEntity.noContent().build();
    }
}
