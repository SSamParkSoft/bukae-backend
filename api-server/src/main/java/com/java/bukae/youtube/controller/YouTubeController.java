package com.java.bukae.youtube.controller;

import com.java.bukae.youtube.dto.YouTubeStatsResponse;
import com.java.bukae.youtube.service.YouTubeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@Tag(name = "YouTube API", description = "유튜브 업로드 및 통계 관리")
@RestController
@RequestMapping("/api/youtube")
@RequiredArgsConstructor
public class YouTubeController {

    private final YouTubeService youTubeService;

    // TODO: 실제로는 @AuthenticationPrincipal 사용
    private static final UUID DUMMY_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Operation(summary = "유튜브 연동 URL 조회", description = "사용자를 구글 로그인 화면으로 보낼 URL을 반환합니다.")
    @GetMapping("/auth/url")
    public ResponseEntity<Map<String, String>> getAuthUrl() throws Exception {
        return ResponseEntity.ok(Map.of("url", youTubeService.getAuthorizationUrl()));
    }

    @Operation(summary = "유튜브 연동 콜백", description = "구글 로그인 후 리다이렉트되는 콜백 API입니다.")
    @GetMapping("/callback")
    public ResponseEntity<String> callback(@RequestParam("code") String code) throws Exception {
        youTubeService.exchangeAndSaveToken(code, DUMMY_USER_ID);
        return ResponseEntity.ok("연동 성공!");
    }

    @Operation(summary = "영상 업로드", description = "생성된 Video ID를 기반으로 유튜브에 업로드합니다.")
    @PostMapping("/upload/{videoId}")
    public ResponseEntity<Map<String, String>> uploadVideo(@PathVariable UUID videoId) throws Exception {
        String url = youTubeService.uploadVideoToYouTube(DUMMY_USER_ID, videoId);
        return ResponseEntity.ok(Map.of("message", "업로드 성공", "url", url));
    }

    @Operation(summary = "통계 조회", description = "해당 비디오의 유튜브 조회수, 좋아요 수를 가져옵니다.")
    @GetMapping("/stats/{videoId}")
    public ResponseEntity<YouTubeStatsResponse> getStats(@PathVariable UUID videoId) throws Exception {
        YouTubeStatsResponse stats = youTubeService.getVideoStats(videoId);
        return ResponseEntity.ok(stats);
    }
}