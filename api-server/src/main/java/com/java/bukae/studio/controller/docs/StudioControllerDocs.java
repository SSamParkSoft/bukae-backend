package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.StudioJobCreateResponse;
import com.java.bukae.studio.dto.StudioJobDetailResponse;
import com.java.bukae.studio.dto.StudioJobRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.UUID;

/**
 * [스튜디오 API 명세]
 * <p>
 * 영상 생성 요청, 조회 등 스튜디오 관련 핵심 API 스펙을 정의합니다.
 * </p>
 */
@Tag(name = "Studio - Video Generation", description = "AI 기반 영상 생성 및 작업 관리 API")
public interface StudioControllerDocs {

        @Operation(summary = "영상 생성 요청 (비동기)", description = """
                        사용자가 입력한 정보(상품, 대본, 옵션)를 바탕으로 영상 생성을 요청합니다.<br>
                        이 요청은 **비동기(Async)**로 처리되며, 즉시 `202 Accepted`와 함께 `jobId`를 반환합니다.<br>
                        이후 진행 상황은 `getStudioJob` API를 통해 **Polling 방식(권장 주기: 3~5초)**으로 확인해야 합니다.
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "202", description = "요청 접수 성공 (작업 대기 중)", content = @Content(schema = @Schema(implementation = StudioJobCreateResponse.class))),
                        @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(hidden = true)))
        })
        ResponseEntity<StudioJobCreateResponse> createStudioJob(
                        @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal,
                        @Parameter(description = "영상 생성 요청 옵션", required = true) @RequestBody StudioJobRequest request);

        @Operation(summary = "영상 제작 상태 상세 조회 (Polling)", description = """
                        특정 작업(Job)의 현재 진행 상태(PENDING, PROCESSING, COMPLETED, FAILED)를 조회합니다.<br>
                        **[Polling 가이드]**<br>
                        - 작업이 완료(`COMPLETED`)되거나 실패(`FAILED`)할 때까지 3~5초 간격으로 이 API를 호출하세요.
                        - 완료 시 `resultVideoUrl` 필드에 최종 영상 URL이 제공됩니다.
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "조회 성공", content = @Content(schema = @Schema(implementation = StudioJobDetailResponse.class))),
                        @ApiResponse(responseCode = "403", description = "본인의 작업이 아님", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "404", description = "존재하지 않는 작업 ID", content = @Content(schema = @Schema(hidden = true)))
        })
        ResponseEntity<StudioJobDetailResponse> getStudioJob(
                        @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal,
                        @Parameter(description = "조회할 작업 ID (UUID)", required = true) @PathVariable UUID jobId);
}