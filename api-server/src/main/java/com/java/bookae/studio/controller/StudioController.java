package com.java.bookae.studio.controller;

import com.java.bookae.studio.dto.StudioJobRequest;
import com.java.bookae.studio.entity.StudioJob;
import com.java.bookae.studio.service.StudioService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/studio")
@RequiredArgsConstructor
public class StudioController {

    private final StudioService studioService;

    @PostMapping("/jobs")
    public ResponseEntity<StudioJob> createStudioJob(@Valid @RequestBody StudioJobRequest request) {
        StudioJob createdJob = studioService.createStudioJob(request);
        return new ResponseEntity<>(createdJob, HttpStatus.ACCEPTED);
    }

    @GetMapping("/jobs/{jobId}")
    public ResponseEntity<StudioJob> getStudioJob(@PathVariable UUID jobId) {
        StudioJob job = studioService.getStudioJobById(jobId);
        return ResponseEntity.ok(job);
    }

    @PatchMapping("/jobs/{jobId}/status")
    public ResponseEntity<StudioJob> updateStudioJobStatus(
            @PathVariable UUID jobId,
            @Valid @RequestBody com.java.bookae.studio.dto.StudioJobStatusUpdateRequest request) {
        StudioJob updatedJob = studioService.updateStudioJobStatus(jobId, request);
        return ResponseEntity.ok(updatedJob);
    }
}
