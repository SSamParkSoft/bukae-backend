package com.java.bukae.video.controller;

import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.service.VideoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Video API", description = "생성된 비디오 조회 및 관리 API")
@RestController
@RequestMapping("/api/v1/videos")
@RequiredArgsConstructor
public class VideoController {

    private final VideoService videoService;

    // 테스트용 더미 유저 ID (인증 구현 전까지 임시 사용)
    // 실제로는 @AuthenticationPrincipal 등으로 대체해야 함
    private static final UUID DUMMY_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Operation(summary = "비디오 상세 조회", description = "Video ID를 사용하여 특정 비디오의 상세 정보를 조회합니다.")
    @GetMapping("/{videoId}")
    public ResponseEntity<VideoResponse> getVideo(@PathVariable UUID videoId) {
        VideoResponse response = videoService.getVideoById(videoId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "내 비디오 목록 조회", description = "현재 유저가 생성한 비디오 목록을 최신순으로 조회합니다.")
    @GetMapping
    public ResponseEntity<List<VideoResponse>> getMyVideos(
            @Parameter(description = "조회할 유저 ID (테스트용, 미입력시 더미 ID 사용)")
            @RequestParam(required = false) UUID userId
    ) {
        // 유저 ID가 없으면 더미 ID 사용 (테스트 편의성)
        UUID targetUserId = (userId != null) ? userId : DUMMY_USER_ID;

        // [수정] 모든 영상 조회(보안 위험) -> 내 영상만 조회
        List<VideoResponse> responses = videoService.getMyVideos(targetUserId);

        return ResponseEntity.ok(responses);
    }

    @Operation(summary = "비디오 삭제", description = "특정 비디오를 삭제합니다. (업로드 기록도 함께 삭제됨)")
    @DeleteMapping("/{videoId}")
    public ResponseEntity<Void> deleteVideo(@PathVariable UUID videoId) {
        videoService.deleteVideo(videoId);
        return ResponseEntity.noContent().build();
    }
}