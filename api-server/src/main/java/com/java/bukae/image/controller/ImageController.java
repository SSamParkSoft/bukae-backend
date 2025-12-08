package com.java.bukae.image.controller;

import com.java.bukae.image.dto.*;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.service.ImageEnrichmentService;
import com.java.bukae.image.service.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 이미지 정보 관리를 위한 컨트롤러
 */
@Tag(name = "이미지 API", description = "이미지 CRUD 및 AI 처리를 위한 API")
@RestController
@RequestMapping("/api/v1/images")
@RequiredArgsConstructor
@Slf4j
public class ImageController {

    private final ImageService imageService;
    private final ImageEnrichmentService imageEnrichmentService;

    /**
     * 새로운 이미지를 생성합니다.
     */
    @Operation(summary = "이미지 생성", description = "새로운 이미지 정보를 시스템에 등록합니다.")
    @PostMapping
    public ResponseEntity<ImageResponse> createImage(@Valid @RequestBody ImageRequest request) {
        log.info("이미지 생성 요청: URL={}", request.getUrl());
        Image createdImage = imageService.createImage(request);
        return new ResponseEntity<>(ImageResponse.from(createdImage), HttpStatus.CREATED);
    }

    /**
     * 모든 이미지 목록을 조회합니다. (페이징 적용)
     */
    @Operation(summary = "모든 이미지 조회 (페이징)", description = "시스템에 등록된 이미지 목록을 페이지 단위로 조회합니다.")
    @GetMapping
    public ResponseEntity<Page<ImageResponse>> getAllImages(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        log.info("이미지 목록 조회 요청: 페이지={}", pageable.getPageNumber());
        Page<ImageResponse> response = imageService.getAllImages(pageable)
                .map(ImageResponse::from);
        return ResponseEntity.ok(response);
    }

    /**
     * 특정 ID(TSID)의 이미지를 조회합니다.
     */
    @Operation(summary = "특정 이미지 조회", description = "ID(TSID)를 사용하여 특정 이미지 정보를 조회합니다.")
    @GetMapping("/{id}")
    public ResponseEntity<ImageResponse> getImageById(@PathVariable Long id) {
        log.info("이미지 조회 요청: ID={}", id);
        Image image = imageService.getImageById(id);
        return ResponseEntity.ok(ImageResponse.from(image));
    }

    /**
     * DTO에 포함된 ID를 사용하여 이미지 정보를 수정합니다.
     */
    @Operation(summary = "이미지 정보 수정", description = "DTO에 포함된 ID를 사용하여 이미지 정보를 수정합니다.")
    @PutMapping
    public ResponseEntity<ImageResponse> updateImage(@Valid @RequestBody ImageRequest request) {
        log.info("이미지 수정 요청: ID={}", request.getId());
        Image updatedImage = imageService.updateImage(request);
        return ResponseEntity.ok(ImageResponse.from(updatedImage));
    }

    /**
     * DTO에 포함된 ID를 사용하여 이미지를 삭제합니다.
     */
    @Operation(summary = "이미지 삭제", description = "DTO에 포함된 ID를 사용하여 이미지를 삭제합니다.")
    @DeleteMapping
    public ResponseEntity<Void> deleteImage(@Valid @RequestBody ImageDeleteRequest request) {
        log.info("이미지 삭제 요청: ID={}", request.getId());
        imageService.deleteImage(request.getId());
        return ResponseEntity.noContent().build();
    }

    /**
     * 선택한 이미지들에 맞춰 AI 쇼츠 대본을 생성합니다.
     */
    @Operation(summary = "AI 쇼츠 대본 생성", description = "선택한 이미지들에 맞춰 AI 대본을 생성합니다.")
    @PostMapping("/script")
    public ResponseEntity<List<ScriptResponse>> generateScript(@RequestBody ScriptRequest request) {
        log.info("AI 대본 생성 요청");
        List<ScriptResponse> list = imageEnrichmentService.generateScripts(request);
        return ResponseEntity.ok(list);
    }
}