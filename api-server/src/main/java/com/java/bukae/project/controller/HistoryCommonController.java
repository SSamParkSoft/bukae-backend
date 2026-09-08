package com.java.bukae.project.controller;

import com.java.bukae.project.service.CommonReferenceAnalysisService;
import com.java.bukae.security.principal.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/history/common")
@RequiredArgsConstructor
public class HistoryCommonController {

    private final CommonReferenceAnalysisService service;

    @GetMapping("/{commonAnalysisId}")
    public ResponseEntity<?> get(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID commonAnalysisId,
            @RequestParam(required = false) String includeSelectedReferences
    ) {
        if ("true".equals(includeSelectedReferences)) {
            return ResponseEntity.ok(service.getOwnedWithSelectedReferences(principal.getId(), commonAnalysisId));
        }
        return ResponseEntity.ok(service.getOwned(principal.getId(), commonAnalysisId));
    }
}
