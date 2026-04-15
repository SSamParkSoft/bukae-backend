package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.DeleteStorageAssetsRequest;
import com.java.bukae.project.dto.response.DeleteStorageAssetsResponse;
import com.java.bukae.project.dto.response.StorageAssetListResponse;
import com.java.bukae.project.service.ProjectStorageAssetService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/storage-assets")
@RequiredArgsConstructor
public class ProjectStorageAssetController {

    private final ProjectStorageAssetService projectStorageAssetService;

    @GetMapping
    public ResponseEntity<StorageAssetListResponse> listStorageAssets(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId
    ) {
        StorageAssetListResponse response = projectStorageAssetService.listBenchmarkSourceAssets(projectId, principal.getId());
        return ResponseEntity.ok(response);
    }

    @DeleteMapping
    public ResponseEntity<DeleteStorageAssetsResponse> deleteStorageAssets(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID projectId,
            @Valid @RequestBody DeleteStorageAssetsRequest request
    ) {
        DeleteStorageAssetsResponse response = projectStorageAssetService.deleteBenchmarkSourceAssets(
                projectId,
                principal.getId(),
                request.paths()
        );
        return ResponseEntity.ok(response);
    }
}
