package com.java.bukae.project.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestParam;

@Tag(name = "History", description = "Project와 Reference 분석을 함께 조회하는 사용자 history API")
public interface HistoryControllerDocs {

    @Operation(summary = "통합 history 조회", description = """
            인증된 사용자의 Project와 Reference 분석 history를 하나의 전역 페이지로 조회합니다.

            `page`는 0-based이며 `size`는 1 이상 20 이하입니다. 기본값은 각각 0과 5입니다.
            `platform`은 INSTAGRAM, YOUTUBE, TIKTOK 중 하나이며 생략하면 전체 플랫폼입니다.
            `sort`는 NEWEST 또는 OLDEST이며 기본값은 NEWEST입니다.
            `categoryId`를 지정하면 category membership으로 전역 union을 필터링합니다.
            `itemType`은 PROJECT, REFERENCE, COMMON 중 하나이며 생략하면 전체 유형입니다.
            `includeMetadata=true`이면 Common memo를 포함합니다. 기본값 false는 기존 strict 응답과 호환됩니다.

            응답의 `itemType=PROJECT` 항목은 기존 ProjectHistoryItemResponse의 모든 표시 필드를
            `project` 안에 유지하고, `project.generationRequestId`를 반드시 포함합니다.
            `itemType=REFERENCE` 항목은 `referenceAnalysisId`를 이용해 Reference 화면으로 이동합니다.
            이 전송 DTO에는 Frontend navigation href를 포함하지 않습니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "통합 history 조회 성공", content = @Content(schema = @Schema(implementation = CombinedHistoryPageResponse.class))),
            @ApiResponse(responseCode = "400", description = "page, size, platform 또는 sort 값이 올바르지 않음", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 필요", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<CombinedHistoryPageResponse> getHistory(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "0-based page number", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "page size, 1..20", example = "5")
            @RequestParam(defaultValue = "5") int size,
            @Parameter(description = "optional platform filter", schema = @Schema(allowableValues = {
                    "INSTAGRAM", "YOUTUBE", "TIKTOK"
            }))
            @RequestParam(required = false) ProjectHistoryPlatform platform,
            @Parameter(description = "global ordering", schema = @Schema(allowableValues = {
                    "NEWEST", "OLDEST"
            }))
            @RequestParam(defaultValue = "NEWEST") ProjectHistorySort sort,
            @Parameter(description = "optional category filter")
            @RequestParam(required = false) java.util.UUID categoryId,
            @Parameter(description = "optional item type filter")
            @RequestParam(required = false) HistoryItemType itemType,
            @Parameter(description = "include opt-in Common metadata")
            @RequestParam(defaultValue = "false") boolean includeMetadata,
            @Parameter(description = "v2 preserves new failure codes; omission keeps the legacy enum set")
            @RequestParam(required = false) String errorContract
    );
}
