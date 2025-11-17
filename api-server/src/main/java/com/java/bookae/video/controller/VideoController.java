package com.java.bookae.video.controller;

import com.java.bookae.video.entity.Video;
import com.java.bookae.video.service.VideoService;
import io.swagger.v3.oas.annotations.Operation;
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

    @Operation(summary = "비디오 상세 조회", description = "Video ID를 사용하여 특정 비디오의 상세 정보를 조회합니다.")
    @GetMapping("/{videoId}")
    public ResponseEntity<Video> getVideo(@PathVariable UUID videoId) {
        Video video = videoService.getVideoById(videoId);
        return ResponseEntity.ok(video);
    }

    @Operation(summary = "비디오 목록 조회", description = "생성된 비디오 전체 목록을 조회합니다.")
    @GetMapping
    public ResponseEntity<List<Video>> getAllVideos() {
        List<Video> videos = videoService.getAllVideos();
        return ResponseEntity.ok(videos);
    }

    @Operation(summary = "비디오 삭제", description = "특정 비디오를 삭제합니다.")
    @DeleteMapping("/{videoId}")
    public ResponseEntity<Void> deleteVideo(@PathVariable UUID videoId) {
        videoService.deleteVideo(videoId);
        return ResponseEntity.noContent().build();
    }
}
