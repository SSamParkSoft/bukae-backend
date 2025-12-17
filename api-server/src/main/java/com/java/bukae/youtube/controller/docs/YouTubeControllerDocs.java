package com.java.bukae.youtube.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.youtube.dto.YouTubeStatsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.UUID;

@Tag(name = "YouTube API", description = "유튜브 채널 연동, 영상 업로드 및 통계 조회")
public interface YouTubeControllerDocs {

    @Operation(
            summary = "유튜브 연동 인증 URL 조회",
            description = "인증된 사용자를 Google OAuth2 인증 화면으로 보내기 위한 URL을 반환합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(example = "{\"url\": \"https://accounts.google.com/o/oauth2/auth?...\"}")))
    })
    ResponseEntity<Map<String, String>> getAuthUrl(
            @Parameter(hidden = true) UserPrincipal principal
    ) throws Exception;

    @Operation(
            summary = "유튜브 연동 콜백 (Redirect)",
            description = "구글 로그인 완료 후 리다이렉트되는 콜백 API. Authorization Code를 토큰으로 교환 및 저장합니다."
    )
    ResponseEntity<String> callback(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "구글 인증 서버로부터 받은 인증 코드", required = true) String code
    ) throws Exception;

    @Operation(
            summary = "영상 업로드 수행",
            description = "제작 완료된 비디오를 사용자의 유튜브 채널에 업로드합니다. **(소유권 검증 포함)**"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(example = "{\"message\": \"업로드 성공\", \"url\": \"https://youtu.be/AbCdEfGhIjK\"}"))),
            @ApiResponse(responseCode = "403", description = "접근 권한 없음 (타인 영상)"),
            @ApiResponse(responseCode = "404", description = "비디오 정보를 찾을 수 없음")
    })
    ResponseEntity<Map<String, String>> uploadVideo(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "업로드할 비디오 ID", required = true) UUID videoId
    ) throws Exception;

    @Operation(
            summary = "유튜브 통계 조회",
            description = "해당 비디오가 유튜브에 업로드되어 있다면, 최신 통계를 가져옵니다. **(소유권 검증 포함)**"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "403", description = "접근 권한 없음 (타인 영상)"),
            @ApiResponse(responseCode = "404", description = "비디오가 존재하지 않거나, 유튜브에 업로드된 기록이 없음")
    })
    ResponseEntity<YouTubeStatsResponse> getStats(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "통계를 조회할 비디오 ID", required = true) UUID videoId
    ) throws Exception;
}