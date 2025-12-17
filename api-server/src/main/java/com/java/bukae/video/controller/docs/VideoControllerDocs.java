package com.java.bukae.video.controller.docs;

import com.java.bukae.exception.ErrorResponse;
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
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Tag(name = "Video - Asset", description = "생성된 영상 조회, 관리 및 시퀀스 발급 API")
public interface VideoControllerDocs {

    @Operation(
            summary = "비디오 상세 조회",
            description = """
                    특정 비디오의 상세 정보를 조회합니다.
                    
                    **[제약 사항]**
                    - **본인이 생성한 비디오만 조회 가능**합니다. (타인의 비디오 조회 시 403)
                    - 삭제된 비디오는 조회할 수 없습니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공",
                    content = @Content(schema = @Schema(implementation = VideoResponse.class))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "권한 없음 (본인 영상이 아님)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "비디오를 찾을 수 없음",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    ResponseEntity<VideoResponse> getVideo(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "조회할 비디오의 UUID", example = "550e8400-e29b-41d4-a716-446655440000", required = true)
            @PathVariable UUID videoId
    );

    @Operation(
            summary = "내 비디오 목록 조회",
            description = """
                    현재 로그인한 유저가 생성한 **모든 비디오 목록**을 조회합니다.
                    
                    - **정렬:** 생성일자 기준 최신순 (DESC)
                    - 비디오가 없을 경우 빈 리스트 `[]`가 반환됩니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공",
                    content = @Content(schema = @Schema(implementation = VideoResponse.class))
            )
    })
    ResponseEntity<List<VideoResponse>> getMyVideos(
            @Parameter(hidden = true) UserPrincipal principal
    );

    @Operation(
            summary = "비디오 삭제",
            description = """
                    특정 비디오를 영구 삭제합니다.
                    
                    **[주의]**
                    - 관련된 **업로드 이력(VideoPost)** 데이터도 함께 삭제됩니다 (Cascade).
                    - **복구할 수 없습니다.**
                    - **본인 영상만 삭제 가능**합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "삭제 성공 (Response Body 없음)"),
            @ApiResponse(
                    responseCode = "403",
                    description = "권한 없음 (본인 영상이 아님)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "대상을 찾을 수 없음",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    ResponseEntity<Void> deleteVideo(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "삭제할 비디오 UUID", required = true)
            @PathVariable UUID videoId
    );

    @Operation(
            summary = "다음 영상 시퀀스(번호표) 발급",
            description = """
                    영상 생성을 시작하기 전, **고유한 순서 번호(Sequence)**를 미리 발급받습니다.
                    
                    **[사용 목적]**
                    - 영상 파일명(예: `video_001.mp4`)을 미리 확정하기 위함
                    - 동시 요청 시에도 중복되지 않는 번호를 보장 (DB Lock 사용)
                    
                    **[참고]**
                    - 이 API는 호출할 때마다 해당 유저의 영상 카운트가 **1씩 영구적으로 증가**합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "발급 성공",
                    content = @Content(schema = @Schema(example = "{\"sequence\": 5}"))
            )
    })
    ResponseEntity<Map<String, Long>> getNextSequence(
            @Parameter(hidden = true) UserPrincipal principal
    );
}