package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.request.StudioJobRequest;
import com.java.bukae.studio.dto.response.StudioJobCreateResponse;
import com.java.bukae.studio.dto.response.StudioJobDetailResponse;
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
@Tag(name = "Studio - Generation", description = "AI 기반 영상 생성 및 작업 관리 API")
public interface StudioControllerDocs {

    @Operation(summary = "영상 생성 요청 (비동기)", description = """
            사용자가 입력한 정보(상품, 대본, 옵션)를 바탕으로 **영상 생성을 요청**합니다.
            <br>
            <h3>⏳ 비동기 처리 프로세스 (Async Workflow)</h3>
            <ol>
                <li>요청 시 즉시 <code>202 Accepted</code> 응답과 함께 <code>jobId</code>가 발급됩니다.</li>
                <li>실제 영상 생성은 백그라운드 Worker에서 진행됩니다.</li>
                <li>생성 완료 여부는 <b>getStudioJob</b> API를 통해 주기적으로 확인해야 합니다.</li>
            </ol>
            <br>
            <h3>💡 Polling 가이드</h3>
            <ul>
                <li><b>권장 주기:</b> <b>3~5초</b> 간격</li>
                <li><b>타임아웃:</b> 평균 생성 시간은 <b>30~60초</b> 내외이나, 대기열 상황에 따라 길어질 수 있습니다.</li>
            </ul>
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
            특정 작업(Job)의 현재 진행 상태를 조회합니다.
            <br>
            <h3>📊 상태 코드 (Status Flow)</h3>
            <ul>
                <li><code>PENDING</code>: 작업 대기 중 (대기열 진입)</li>
                <li><code>PROCESSING</code>: 영상 생성 중 (AI 이미지/음성 합성)</li>
                <li><code>COMPLETED</code>: 생성 완료 (<code>resultVideoUrl</code> 확인 가능)</li>
                <li><code>FAILED</code>: 생성 실패 (<code>failureMessage</code> 확인)</li>
            </ul>
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "조회 성공 (상태 필드 확인)", content = @Content(schema = @Schema(implementation = StudioJobDetailResponse.class))),
            @ApiResponse(responseCode = "403", description = "본인의 작업이 아님", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", description = "존재하지 않는 작업 ID", content = @Content(schema = @Schema(hidden = true)))
    })
    ResponseEntity<StudioJobDetailResponse> getStudioJob(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Parameter(description = "조회할 작업 ID (UUID)", required = true) @PathVariable UUID jobId);

    @Operation(summary = "영상 제작 취소", description = "진행 중인 영상 생성을 취소합니다. (Passive Cancellation: 결과 무시)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "취소 요청 접수 완료 (상태: CANCELLED)"),
            @ApiResponse(responseCode = "403", description = "본인의 작업이 아님", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", description = "존재하지 않는 작업 ID", content = @Content(schema = @Schema(hidden = true)))
    })
    ResponseEntity<Void> cancelStudioJob(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Parameter(description = "취소할 작업 ID (UUID)", required = true) @PathVariable UUID jobId);
}
