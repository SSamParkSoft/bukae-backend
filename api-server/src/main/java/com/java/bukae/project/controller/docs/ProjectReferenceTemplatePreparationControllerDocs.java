package com.java.bukae.project.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.project.dto.request.CreateReferenceTemplatePreparationRequest;
import com.java.bukae.project.dto.response.ReferenceTemplatePreparationResponse;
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
import org.springframework.web.bind.annotation.RequestBody;

import java.util.UUID;

@Tag(name = "Project - Reference Template Preparation", description = "레퍼런스 템플릿 제작 방식 준비 API")
public interface ProjectReferenceTemplatePreparationControllerDocs {

    @Operation(summary = "레퍼런스 템플릿 준비 시작", description = """
            완료된 benchmark analysis를 기준으로 레퍼런스 자막/씬 구조 템플릿 준비를 시작합니다.

            응답의 `preparationId`로 `GET /planning/reference-template/preparations/{preparationId}`를 polling합니다.
            완료 조건은 `status=COMPLETED`입니다. AI worker 결과가 오기 전까지 완료 결과를 만들지 않습니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "템플릿 준비 요청 큐잉 성공", content = @Content(schema = @Schema(implementation = ReferenceTemplatePreparationResponse.class))),
            @ApiResponse(responseCode = "400", description = "완료된 benchmark analysis 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 benchmark analysis를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<ReferenceTemplatePreparationResponse> createPreparation(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @RequestBody(required = false)
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "템플릿 준비 기준 benchmark analysis. 생략하면 최신 완료 분석을 사용한다.",
                    required = false,
                    content = @Content(schema = @Schema(implementation = CreateReferenceTemplatePreparationRequest.class), examples = {
                            @ExampleObject(name = "Latest completed analysis", value = "{}"),
                            @ExampleObject(name = "Specific analysis", value = """
                                    {
                                      "benchmarkAnalysisId": "550e8400-e29b-41d4-a716-446655440000"
                                    }
                                    """)
                    })
            )
            CreateReferenceTemplatePreparationRequest request
    );

    @Operation(summary = "레퍼런스 템플릿 준비 상태 조회", description = """
            특정 템플릿 준비 요청의 상태와 완료 결과 surface를 조회합니다.

            완료 응답에는 `displayFramework`, `slots`, `sourceMappings`, `generationContext`가 포함됩니다.
            실패 시 `lastErrorCode`, `lastErrorMessage`를 복구 UI에 사용할 수 있습니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "템플릿 준비 조회 성공", content = @Content(schema = @Schema(implementation = ReferenceTemplatePreparationResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 준비 요청을 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<ReferenceTemplatePreparationResponse> getPreparation(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Preparation UUID", required = true) @PathVariable UUID preparationId
    );
}
