package com.java.bukae.project.controller.docs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.UUID;

@Tag(name = "Project - Generation", description = "최종 기획안 기준 촬영가이드/스크립트 생성, 조회, artifact API")
public interface ProjectGenerationControllerDocs {

    @Operation(summary = "Generation 시작", description = """
            최종 기획안을 기준으로 촬영가이드와 스크립트 생성을 시작합니다.

            **전제 조건**
            - `finalize_planning` 완료 후 생성된 최종 기획안이 있어야 합니다.
            - MVP에서는 별도 사용자 승인 화면을 노출하지 않습니다. `REVIEW_READY` 기획안은 이 API 진입 시 내부 승인 처리됩니다.
            - `platformType`은 프로젝트 상세의 immutable `platformType` snapshot과 동일한
              `INSTAGRAM`, `YOUTUBE`, `TIKTOK` 중 하나를 전달해야 합니다.
            - compatibility rollout 동안 누락 요청은 관찰만 하며 retention ACTIVE snapshot을 만들지 않습니다.
              프로젝트 snapshot이 없는 재개 요청은 400/C001로 거절합니다.

            **응답 처리**
            - 응답의 `generationRequestId`를 저장하고 `GET /generations/{generationRequestId}`를 polling합니다.
            - 완료 조건은 `generationStatus=COMPLETED`입니다.

            **직접 benchmark generation v1**
            - 완료된 기존 benchmark analysis만 사용하며 `sourceType=BENCHMARK`를 전달합니다.
            - `benchmarkAnalysisId`와 `outputProfile=SHOOTING_GUIDE_SCRIPT_V1`를 전달하고 `Idempotency-Key` header를 필수로 사용합니다.
            - Backend가 project/benchmark 기반 generation context와 brief를 서버에서 resolve합니다.
            - intake/planning/subtitle/narration/script-edit 단계는 호출하지 않습니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "generation 요청 큐잉 성공", content = @Content(schema = @Schema(implementation = GenerationResponse.class))),
            @ApiResponse(responseCode = "400", description = "생성 가능한 최종 기획안 없음, 이미 생성 중, 잘못된 variant count", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 브리프 버전을 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<GenerationResponse> createGeneration(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Direct benchmark generation idempotency key")
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false)
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "generation 실행 옵션. platformType은 프로젝트 상세 snapshot과 일치해야 한다.",
                    required = true,
                    content = @Content(schema = @Schema(implementation = CreateGenerationRequest.class), examples = {
                            @ExampleObject(name = "Default generation", value = """
                                    {
                                      "platformType": "INSTAGRAM"
                                    }
                                    """),
                            @ExampleObject(name = "Specific brief", value = """
                                    {
                                      "briefVersionId": "550e8400-e29b-41d4-a716-446655440000",
                                      "generationMode": "single",
                                      "variantCount": 1,
                                      "platformType": "INSTAGRAM"
                                    }
                                    """),
                            @ExampleObject(name = "Direct benchmark generation v1", value = """
                                    {
                                      "sourceType": "BENCHMARK",
                                      "benchmarkAnalysisId": "550e8400-e29b-41d4-a716-446655440000",
                                      "outputProfile": "SHOOTING_GUIDE_SCRIPT_V1"
                                    }
                                    """)
                            })
            )
            CreateGenerationRequest request
    );

    @Operation(summary = "Generation 상태/결과 조회", description = """
            특정 generation 요청의 상태와 preview surface를 조회합니다.

            **프론트 렌더링 기준**
            - `generationStatus`가 `PREPARING`, `GENERATING_GUIDE`, `GENERATING_SCRIPT`, `REVIEWING`이면 polling을 유지합니다.
            - `generationStatus=COMPLETED`이면 `guidePreview`, `scriptPreview`, `artifacts`를 렌더링합니다.
            - `failure`가 있으면 `summary`, `retryable`, `suggestedAction`을 사용자 복구 UI에 사용합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "generation 조회 성공", content = @Content(schema = @Schema(implementation = GenerationResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 generation request를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<GenerationResponse> getGeneration(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Generation request UUID", required = true) @PathVariable UUID generationRequestId
    );

    @Operation(summary = "Generation artifact 원문 조회", description = """
            생성된 artifact 원문을 조회합니다.

            `GUIDE_JSON`은 `application/json`으로, `SCRIPT_MD` 등 그 외 artifact는 현재 markdown text로 반환됩니다.
            프론트가 안정적인 화면을 구성할 때는 우선 `GET /generations/{generationRequestId}`의 preview surface를 사용하고,
            다운로드/원문 보기에서 이 endpoint를 사용합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "artifact 조회 성공", content = @Content(schema = @Schema(implementation = String.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트, generation request 또는 artifact를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<String> getArtifact(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Generation request UUID", required = true) @PathVariable UUID generationRequestId,
            @Parameter(description = "Artifact type", required = true, schema = @Schema(allowableValues = {
                    "GUIDE_JSON", "SCRIPT_MD", "SUBTITLE_PLAN_JSON", "SHOTLIST_JSON", "VARIANT_BUNDLE_JSON"
            })) @PathVariable GeneratedArtifactType artifactType
    ) throws JsonProcessingException;
}
