package com.java.bookae.edit.controller;

import com.java.bookae.edit.dto.VideoEditProgressUpdateRequest;
import com.java.bookae.edit.dto.VideoEditRequest;
import com.java.bookae.edit.dto.VideoEditStatusUpdateRequest;
import com.java.bookae.edit.entity.VideoEdit;
import com.java.bookae.edit.service.VideoEditService;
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

@Tag(name = "Video Edit API", description = "AI 영상 편집 작업 API")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class VideoEditController {

    private final VideoEditService videoEditService;
    private static final Logger logger = LoggerFactory.getLogger(VideoEditController.class);

    @Operation(summary = "신규 편집 작업 생성", description = "특정 비디오에 속하는 신규 AI 영상 편집 작업을 생성하고 큐에 등록합니다.")
    @PostMapping("/videos/{videoId}/edits")
    public ResponseEntity<VideoEdit> createVideoEdit(
            @PathVariable UUID videoId,
            @Valid @RequestBody VideoEditRequest request) {
        logger.info(">> 신규 편집 작업 요청 수신: videoId={}, rawVideoUrl={}, productUrl={}", videoId, request.getRawVideoUrl(), request.getProductUrl());
        VideoEdit newEdit = videoEditService.createVideoEdit(videoId, request.getRawVideoUrl(), request.getProductUrl());
        logger.info("<< 신규 편집 작업 생성 완료: editId={}", newEdit.getId());
        return new ResponseEntity<>(newEdit, HttpStatus.ACCEPTED);
    }

    @Operation(summary = "편집 작업 상태 조회", description = "Edit ID를 사용하여 특정 편집 작업의 현재 상태(QUEUED, EDITING, COMPLETED 등)와 결과물 정보를 조회합니다.")
    @GetMapping("/edits/{editId}")
    public ResponseEntity<VideoEdit> getVideoEdit(@PathVariable UUID editId) {
        logger.info(">> 편집 작업 상태 조회 요청 수신: editId={}", editId);
        VideoEdit videoEdit = videoEditService.getVideoEditById(editId);
        logger.info("<< 편집 작업 상태 조회 완료: editId={}, status={}", videoEdit.getId(), videoEdit.getStatus());
        return ResponseEntity.ok(videoEdit);
    }

    @Operation(summary = "비디오별 편집 작업 목록 조회", description = "특정 비디오에 속한 편집 작업 목록을 페이지네이션으로 조회합니다.")
    @GetMapping("/videos/{videoId}/edits")
    public ResponseEntity<Page<VideoEdit>> getVideoEditsByVideoId(
            @PathVariable UUID videoId,
            Pageable pageable) {
        logger.info(">> 비디오별 편집 작업 목록 조회 요청 수신: videoId={}, pageable={}", videoId, pageable);
        Page<VideoEdit> videoEditPage = videoEditService.getVideoEditsByVideoId(videoId, pageable);
        logger.info("<< 비디오별 편집 작업 목록 조회 완료: totalElements={}", videoEditPage.getTotalElements());
        return ResponseEntity.ok(videoEditPage);
    }

    @Operation(summary = "편집 작업 상태 업데이트 (테스트용)", description = "특정 편집 작업의 상태를 강제로 변경하고, WebSocket으로 클라이언트에게 알림을 보냅니다.")
    @PutMapping("/edits/{editId}/status")
    public ResponseEntity<VideoEdit> updateVideoEditStatus(
            @PathVariable UUID editId,
            @RequestBody VideoEditStatusUpdateRequest request) {
        logger.info(">> 편집 작업 상태 업데이트 요청 수신: editId={}, request={}", editId, request);
        VideoEdit updatedEdit = videoEditService.updateEditStatus(editId, request);
        logger.info("<< 편집 작업 상태 업데이트 완료: editId={}, newStatus={}", updatedEdit.getId(), updatedEdit.getStatus());
        return ResponseEntity.ok(updatedEdit);
    }

    @Operation(summary = "편집 작업 진행 상태 업데이트 (내부용)", description = "Worker가 호출하는 내부용 API. 편집 작업의 현재 단계와 상태를 업데이트하고 WebSocket으로 알림을 보냅니다.")
    @PatchMapping("/edits/{editId}/progress")
    public ResponseEntity<VideoEdit> updateEditProgress(
            @PathVariable UUID editId,
            @RequestBody VideoEditProgressUpdateRequest request) {
        logger.info(">> 편집 작업 진행 상태 업데이트 요청 수신: editId={}, request={}", editId, request);
        VideoEdit updatedEdit = videoEditService.updateEditProgress(editId, request);
        logger.info("<< 편집 작업 진행 상태 업데이트 완료: editId={}, newStatus={}, newProgress={}", updatedEdit.getId(), updatedEdit.getStatus(), updatedEdit.getProgressDetail());
        return ResponseEntity.ok(updatedEdit);
    }
}
