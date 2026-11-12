package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.dto.request.CreateReferencePromptRequest;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryPageResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferencePromptResponse;
import com.java.bukae.project.dto.response.ReferencePlanningGuideResponse;
import com.java.bukae.project.dto.response.ReferenceArtifactUseResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.project.service.ReferencePlanningGuideService;
import com.java.bukae.project.admission.PublicAdmissionCoordinator;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.java.bukae.project.dto.response.ReferenceFailurePublicMapper.isV2;

@RestController
@RequestMapping("/api/v1/reference-analyses")
@RequiredArgsConstructor
public class ReferenceIntelligenceController {

    private final ReferenceIntelligenceService referenceIntelligenceService;
    private final PublicAdmissionCoordinator admissionCoordinator;
    private final ReferencePlanningGuideService planningGuideService;

    @PostMapping
    public ResponseEntity<ReferenceAnalysisResponse> createIndividual(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateReferenceAnalysisRequest request,
            @RequestParam(required = false) String errorContract
    ) {
        // Followers can request a different wire contract; project only after the shared admission completes.
        ReferenceAnalysisResponse admitted = admissionCoordinator.admit(principal.getId(), "REFERENCE_ANALYSIS", idempotencyKey, request,
                () -> referenceIntelligenceService.createIndividual(principal.getId(), request, idempotencyKey, true));
        return ResponseEntity.ok(admitted.forErrorContract(isV2(errorContract)));
    }

    @GetMapping("/{referenceAnalysisId}")
    public ResponseEntity<ReferenceAnalysisResponse> getIndividual(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID referenceAnalysisId,
            @RequestParam(required = false) String errorContract
    ) {
        return ResponseEntity.ok(isV2(errorContract)
                ? referenceIntelligenceService.getIndividual(principal.getId(), referenceAnalysisId, true)
                : referenceIntelligenceService.getIndividual(principal.getId(), referenceAnalysisId));
    }

    @GetMapping("/{referenceAnalysisId}/planning-guide")
    public ResponseEntity<ReferencePlanningGuideResponse> getPlanningGuide(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID referenceAnalysisId
    ) {
        return ResponseEntity.ok(planningGuideService.getGuide(principal.getId(), referenceAnalysisId));
    }

    @PostMapping("/{referenceAnalysisId}/artifacts/use")
    public ResponseEntity<ReferenceArtifactUseResponse> useArtifact(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID referenceAnalysisId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ReferenceArtifactUseRequest request
    ) {
        return ResponseEntity.ok(referenceIntelligenceService.useArtifact(
                principal.getId(), referenceAnalysisId, request, idempotencyKey));
    }

    @GetMapping
    public ResponseEntity<ReferenceAnalysisHistoryPageResponse> history(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) ReferenceAnalysisStatus status,
            @RequestParam(defaultValue = "CREATED_AT_DESC") String sort,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) ProjectHistoryPlatform platform,
            @RequestParam(required = false) String errorContract
    ) {
        return ResponseEntity.ok(referenceIntelligenceService.history(
                principal.getId(), page, size, status, sort, categoryId, platform));
    }

    @PostMapping("/prompts")
    public ResponseEntity<ReferencePromptResponse> createPrompt(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateReferencePromptRequest request
    ) {
        return ResponseEntity.ok(referenceIntelligenceService.createPrompt(principal.getId(), request, idempotencyKey));
    }

    @GetMapping("/prompts/{promptId}")
    public ResponseEntity<ReferencePromptResponse> getPrompt(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID promptId
    ) {
        return ResponseEntity.ok(referenceIntelligenceService.getPrompt(principal.getId(), promptId));
    }
}
