package com.java.bukae.video.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.video.dto.VideoResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.UUID;

@Tag(name = "Video - Asset", description = "생성된 비디오 조회 및 관리 API")
public interface VideoControllerDocs {

    @Operation(
            summary = "비디오 상세 조회 (소유권 검증)",
            description = "Video ID를 사용하여 특정 비디오의 상세 정보를 조회합니다. **본인이 생성한 비디오만 접근 가능**합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공",
                    content = @Content(schema = @Schema(implementation = VideoResponse.class))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "접근 권한 없음 (타인 영상)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "존재하지 않는 Video ID",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<VideoResponse> getVideo(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "조회할 비디오 ID", required = true) UUID videoId
    );

    @Operation(
            summary = "내 비디오 목록 조회",
            description = "현재 로그인한 유저가 생성한 비디오 목록을 최신순으로 조회합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공 (리스트 반환)",
                    content = @Content(schema = @Schema(implementation = VideoResponse.class))
            )
    })
    ResponseEntity<List<VideoResponse>> getMyVideos(
            @Parameter(hidden = true) UserPrincipal principal
    );

    @Operation(
            summary = "비디오 삭제 (소유권 검증)",
            description = "특정 비디오를 삭제합니다. 관련된 업로드 기록(VideoPost)도 함께 삭제됩니다. **본인 영상만 삭제 가능**합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "삭제 성공 (No Content)"),
            @ApiResponse(responseCode = "403", description = "접근 권한 없음 (타인 영상)"),
            @ApiResponse(responseCode = "404", description = "존재하지 않는 Video ID")
    })
    ResponseEntity<Void> deleteVideo(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "삭제할 비디오 ID", required = true) UUID videoId
    );
}