package com.java.bukae.project.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.project.dto.request.RequestBriefRevisionRequest;
import com.java.bukae.project.dto.response.BriefDetailResponse;
import com.java.bukae.project.dto.response.BriefSummaryResponse;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.UUID;

@Tag(name = "Project - Brief", description = "Planning finalize 이후 최종 기획안 조회 및 내부 호환 API")
public interface ProjectBriefControllerDocs {

    @Operation(summary = "브리프 목록 조회", description = """
            프로젝트의 브리프 버전 목록을 최신순으로 조회합니다.

            `GET /planning`에서 `readyForApproval=true`가 되면 이 API로 최신 최종 기획안을 찾고,
            선택한 `briefVersionId`를 상세 조회에 사용합니다. MVP에서는 별도 사용자 승인 화면을 노출하지 않습니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "브리프 목록 조회 성공", content = @Content(array = @ArraySchema(schema = @Schema(implementation = BriefSummaryResponse.class)))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<List<BriefSummaryResponse>> getBriefs(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId
    );

    @Operation(summary = "브리프 상세 조회", description = """
            특정 브리프 버전의 상세 기획안, adaptation rules, risk report를 조회합니다.

            프론트는 최종 기획안 preview에서 `projectBrief`, `adaptationRules`, `riskReport`, `planningSummary`를 렌더링합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "브리프 상세 조회 성공", content = @Content(schema = @Schema(implementation = BriefDetailResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 브리프 버전을 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<BriefDetailResponse> getBrief(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Brief version UUID", required = true) @PathVariable UUID briefVersionId
    );

    @Operation(summary = "브리프 내부 승인(호환)", description = """
            `REVIEW_READY` 브리프를 승인하고 project를 generation 단계로 전환합니다.

            MVP 신규 플로우에서는 finalize 완료 시 서버가 내부 승인하므로 프론트가 이 API를 사용자 액션으로 노출하지 않습니다.
            과거 `REVIEW_READY` 데이터 또는 운영 보정용 호환 API로만 사용합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "브리프 내부 승인 성공", content = @Content(schema = @Schema(implementation = BriefDetailResponse.class))),
            @ApiResponse(responseCode = "400", description = "REVIEW_READY 상태가 아닌 브리프 내부 승인 시도", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 브리프 버전을 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<BriefDetailResponse> approveBrief(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Brief version UUID", required = true) @PathVariable UUID briefVersionId
    );

    @Operation(summary = "브리프 수정 요청", description = """
            현재 브리프에 대한 수정 요청을 planning revision으로 되돌립니다.

            이 API의 응답은 source brief detail입니다. 다음 질문/수정 반영 상태는 `GET /planning` polling으로 확인합니다.
            generation이 진행 중인 프로젝트에서는 수정 요청이 거절됩니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "브리프 수정 요청 큐잉 성공", content = @Content(schema = @Schema(implementation = BriefDetailResponse.class))),
            @ApiResponse(responseCode = "400", description = "생성 중 수정 요청 또는 잘못된 revision note", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트 또는 브리프 버전을 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<BriefDetailResponse> requestRevision(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @Parameter(description = "Brief version UUID", required = true) @PathVariable UUID briefVersionId,
            @RequestBody @Parameter(description = "revision note payload", required = true) RequestBriefRevisionRequest request
    );
}
