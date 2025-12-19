package com.java.bukae.video.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.dto.VideoSequenceResponse; // 새로 추가된 DTO Import
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;
import java.util.UUID;

@Tag(name = "Video - Asset Management", description = "영상 자원(Asset) 조회, 삭제 및 생성 시퀀스 관리 API")
public interface VideoControllerDocs {

    @Operation(
            summary = "영상 상세 정보 조회",
            description = """
                    특정 영상(Video)의 메타데이터와 상세 정보를 조회합니다.
                    
                    **[권한 정책]**
                    - **Resource Owner Only:** 본인이 생성한 영상만 조회할 수 있습니다.
                    - 타인의 영상을 조회하려 할 경우 `403 Forbidden`이 발생합니다.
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
                    description = "권한 없음 (타인의 영상 접근)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "존재하지 않는 영상 ID",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    ResponseEntity<VideoResponse> getVideo(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "조회할 영상의 UUID", example = "550e8400-e29b-41d4-a716-446655440000", required = true)
            @PathVariable UUID videoId
    );

    @Operation(
            summary = "내 영상 목록 조회 (보관함)",
            description = """
                    로그인한 사용자가 생성한 **모든 영상 목록**을 조회합니다.
                    
                    **[조회 규칙]**
                    - **정렬:** 생성일자 기준 내림차순 (최신순)
                    - 데이터가 없을 경우 `[]` (빈 배열)을 반환합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = VideoResponse.class)))
            )
    })
    ResponseEntity<List<VideoResponse>> getMyVideos(
            @Parameter(hidden = true) UserPrincipal principal
    );

    @Operation(
            summary = "영상 영구 삭제",
            description = """
                    특정 영상을 시스템에서 **영구적으로 삭제(Hard Delete)**합니다.
                    
                    **[삭제 정책]**
                    - **Cascade:** 영상과 연결된 '업로드 게시글(VideoPost)' 및 '파일'이 함께 삭제됩니다.
                    - **Irreversible:** 삭제 후 복구가 불가능합니다.
                    - **Owner Check:** 본인의 영상만 삭제할 수 있습니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "삭제 성공 (No Content)"),
            @ApiResponse(
                    responseCode = "403",
                    description = "삭제 권한 없음 (타인의 영상)",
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
            @Parameter(description = "삭제할 영상의 UUID", required = true)
            @PathVariable UUID videoId
    );

    @Operation(
            summary = "영상 생성 시퀀스(번호표) 발급",
            description = """
                    새로운 영상을 생성하기 전, **고유한 순번(Sequence)**을 선점하여 발급받습니다.
                    
                    **[사용 목적]**
                    - **Naming Convention:** 생성될 영상의 제목(예: `My Video #5`)을 미리 결정하기 위함입니다.
                    - **Concurrency Control:** 다중 요청 시에도 중복되지 않는 번호를 보장합니다 (DB Lock).
                    
                    **[주의 사항]**
                    - 이 API 호출 시 내부 카운터가 즉시 증가하며, 실제 영상 생성을 취소해도 카운트는 롤백되지 않습니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "발급 성공",
                    content = @Content(schema = @Schema(implementation = VideoSequenceResponse.class))
            )
    })
    ResponseEntity<VideoSequenceResponse> getNextSequence(
            @Parameter(hidden = true) UserPrincipal principal
    );
}