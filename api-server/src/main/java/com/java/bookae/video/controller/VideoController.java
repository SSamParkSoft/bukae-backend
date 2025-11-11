package com.java.bookae.video.controller;

import com.java.bookae.video.dto.VideoRequest;
import com.java.bookae.video.entity.Video;
import com.java.bookae.video.service.VideoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "Video API", description = "비디오 관리 API")
@RestController
@RequestMapping("/api/v1/videos")
@RequiredArgsConstructor
public class VideoController {

    private final VideoService videoService;
    private static final Logger logger = LoggerFactory.getLogger(VideoController.class);

    @Operation(summary = "신규 비디오 생성", description = "새로운 비디오를 생성합니다.")
    @PostMapping
    public ResponseEntity<Video> createVideo(@Valid @RequestBody VideoRequest request) {
        logger.info(">> 신규 비디오 생성 요청 수신: videoName={}", request.getVideoName());
        Video newVideo = videoService.createVideo(request);
        logger.info("<< 신규 비디오 생성 완료: videoId={}", newVideo.getId());
        return new ResponseEntity<>(newVideo, HttpStatus.CREATED);
    }

    @Operation(summary = "비디오 상세 조회", description = "Video ID를 사용하여 특정 비디오의 상세 정보를 조회합니다.")
    @GetMapping("/{videoId}")
    public ResponseEntity<Video> getVideo(@PathVariable UUID videoId) {
        logger.info(">> 비디오 상세 조회 요청 수신: videoId={}", videoId);
        Video video = videoService.getVideoById(videoId);
        logger.info("<< 비디오 상세 조회 완료: videoId={}", video.getId());
        return ResponseEntity.ok(video);
    }

    @Operation(summary = "비디오 목록 조회", description = "페이지네이션을 적용하여 비디오 전체 목록을 조회합니다.")
    @GetMapping
    public ResponseEntity<Page<Video>> getAllVideos(Pageable pageable) {
        logger.info(">> 비디오 목록 조회 요청 수신: pageable={}", pageable);
        Page<Video> videoPage = videoService.getAllVideos(pageable);
        logger.info("<< 비디오 목록 조회 완료: totalElements={}", videoPage.getTotalElements());
        return ResponseEntity.ok(videoPage);
    }

    @Operation(summary = "비디오 정보 수정", description = "특정 비디오의 이름, 설명 등 정보를 수정합니다.")
    @PutMapping("/{videoId}")
    public ResponseEntity<Video> updateVideo(@PathVariable UUID videoId, @Valid @RequestBody VideoRequest request) {
        logger.info(">> 비디오 정보 수정 요청 수신: videoId={}", videoId);
        Video updatedVideo = videoService.updateVideo(videoId, request);
        logger.info("<< 비디오 정보 수정 완료: videoId={}", updatedVideo.getId());
        return ResponseEntity.ok(updatedVideo);
    }

    @Operation(summary = "비디오 삭제", description = "특정 비디오를 삭제합니다. 관련된 모든 편집 작업도 함께 삭제됩니다.")
    @DeleteMapping("/{videoId}")
    public ResponseEntity<Void> deleteVideo(@PathVariable UUID videoId) {
        logger.info(">> 비디오 삭제 요청 수신: videoId={}", videoId);
        videoService.deleteVideo(videoId);
        logger.info("<< 비디오 삭제 완료: videoId={}", videoId);
        return ResponseEntity.noContent().build();
    }
}
