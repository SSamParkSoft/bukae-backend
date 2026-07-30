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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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
}
