package com.java.bukae.youtube.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.youtube.controller.docs.YouTubeControllerDocs;
import com.java.bukae.youtube.dto.YouTubeStatsResponse;
import com.java.bukae.youtube.service.YouTubeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/youtube")
@RequiredArgsConstructor
public class YouTubeController implements YouTubeControllerDocs {

    private final YouTubeService youTubeService;

    @Override
    @GetMapping("/auth/url")
    public ResponseEntity<Map<String, String>> getAuthUrl(
            @AuthenticationPrincipal UserPrincipal principal
    ) throws Exception {
        log.info("📹 [API] 유튜브 연동 인증 URL 요청 - User: {}", principal.getId());
        return ResponseEntity.ok(Map.of("url", youTubeService.getAuthorizationUrl()));
    }

    @Override
    @GetMapping("/callback")
    public ResponseEntity<String> callback(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam("code") String code
    ) throws Exception {
        log.info("🔄 [API] 유튜브 연동 콜백 수신 - User: {}, Code 길이: {}", principal.getId(), code.length());
        // [참고] 콜백 시점에도 세션이 유지된다고 가정하고 principal.getId() 사용
        youTubeService.exchangeAndSaveToken(code, principal.getId());
        return ResponseEntity.ok("유튜브 채널 연동이 성공적으로 완료되었습니다!");
    }

    @Override
    @PostMapping("/upload/{videoId}")
    public ResponseEntity<Map<String, String>> uploadVideo(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID videoId
    ) throws Exception {
        log.info("🚀 [API] 유튜브 영상 업로드 요청 - User: {}, VideoID: {}", principal.getId(), videoId);

        String url = youTubeService.uploadVideoToYouTube(principal.getId(), videoId);

        log.info("✅ [API] 업로드 완료 - URL: {}", url);
        return ResponseEntity.ok(Map.of("message", "업로드 성공", "url", url));
    }

    @Override
    @GetMapping("/stats/{videoId}")
    public ResponseEntity<YouTubeStatsResponse> getStats(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID videoId
    ) throws Exception {
        log.info("📊 [API] 유튜브 통계 조회 요청 - User: {}, VideoID: {}", principal.getId(), videoId);

        YouTubeStatsResponse stats = youTubeService.getVideoStats(principal.getId(), videoId);
        return ResponseEntity.ok(stats);
    }
}