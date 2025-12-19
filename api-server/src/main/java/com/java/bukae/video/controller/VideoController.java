package com.java.bukae.video.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.video.controller.docs.VideoControllerDocs;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.dto.VideoSequenceResponse; // 새로 추가된 DTO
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
            @PathVariable(name = "videoId") UUID videoId
    ) {
        log.info("🎥 [API] 비디오 상세 조회 - User: {}, VideoID: {}", principal.getId(), videoId);
        return ResponseEntity.ok(videoService.getVideo(principal.getId(), videoId));
    }

    @Override
    @GetMapping
    public ResponseEntity<List<VideoResponse>> getMyVideos(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        log.info("📂 [API] 내 비디오 목록 조회 - User: {}", principal.getId());
        return ResponseEntity.ok(videoService.getMyVideos(principal.getId()));
    }

    @Override
    @DeleteMapping("/{videoId}")
    public ResponseEntity<Void> deleteVideo(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable(name = "videoId") UUID videoId
    ) {
        log.info("🗑️ [API] 비디오 삭제 - User: {}, VideoID: {}", principal.getId(), videoId);
        videoService.deleteVideo(principal.getId(), videoId);
        return ResponseEntity.noContent().build();
    }

    @Override
    @PostMapping("/sequence")
    public ResponseEntity<VideoSequenceResponse> getNextSequence(
                                                                  @AuthenticationPrincipal UserPrincipal principal
    ) {
        log.info("🎫 [API] 시퀀스(번호표) 발급 요청 - User: {}", principal.getId());
        Long nextSequence = videoService.reserveNextSequence(principal.getId());
        return ResponseEntity.ok(new VideoSequenceResponse(nextSequence));
    }
}