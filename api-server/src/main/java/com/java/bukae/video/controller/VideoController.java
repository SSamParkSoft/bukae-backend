package com.java.bukae.video.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.video.controller.docs.VideoControllerDocs;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/videos")
@RequiredArgsConstructor
public class VideoController implements VideoControllerDocs {

    private final VideoService videoService;

    @Override
    @GetMapping("/{videoId}")
    public ResponseEntity<VideoResponse> getVideo(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID videoId
    ) {
        log.info("🎥 [API] 비디오 상세 조회 요청 - User: {}, VideoID: {}", principal.getId(), videoId);
        VideoResponse response = videoService.getVideo(principal.getId(), videoId);
        return ResponseEntity.ok(response);
    }

    @Override
    @GetMapping
    public ResponseEntity<List<VideoResponse>> getMyVideos(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        UUID userId = principal.getId();

        log.info("📂 [API] 내 비디오 목록 조회 요청 - UserID: {}", userId);

        List<VideoResponse> responses = videoService.getMyVideos(userId);
        return ResponseEntity.ok(responses);
    }

    @Override
    @DeleteMapping("/{videoId}")
    public ResponseEntity<Void> deleteVideo(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID videoId
    ) {
        log.info("🗑️ [API] 비디오 삭제 요청 - User: {}, VideoID: {}", principal.getId(), videoId);
        videoService.deleteVideo(principal.getId(), videoId);
        return ResponseEntity.noContent().build();
    }
}