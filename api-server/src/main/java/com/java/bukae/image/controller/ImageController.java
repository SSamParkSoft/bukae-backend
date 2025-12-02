package com.java.bukae.image.controller;

import com.java.bukae.gemini.dto.imageScriptPair;
import com.java.bukae.image.dto.ImageRequest;
import com.java.bukae.image.dto.ScriptRequest;
import com.java.bukae.image.dto.ScriptResponse;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.service.ImageEnrichmentService;
import com.java.bukae.image.service.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * 이미지 정보 관리를 위한 컨트롤러
 */
@Tag(name = "Image API", description = "이미지 CRUD를 위한 API")
@RestController
@RequestMapping("/api/v1/images")
@RequiredArgsConstructor
public class ImageController {

    private final ImageService imageService;
    private final ImageEnrichmentService imageEnrichmentService;

    /**
     * 새로운 이미지를 생성합니다.
     * @param request 이미지 생성 요청 정보
     * @return 생성된 이미지 정보
     */
    @Operation(summary = "이미지 생성", description = "새로운 이미지 정보를 시스템에 등록합니다.")
    @PostMapping
    public ResponseEntity<Image> createImage(@Valid @RequestBody ImageRequest request) {
        Image createdImage = imageService.createImage(request);
        return new ResponseEntity<>(createdImage, HttpStatus.CREATED);
    }

    /**
     * 모든 이미지 목록을 조회합니다.
     * @return 이미지 정보 목록
     */
    @Operation(summary = "모든 이미지 조회", description = "시스템에 등록된 모든 이미지 목록을 조회합니다.")
    @GetMapping
    public ResponseEntity<List<Image>> getAllImages() {
        List<Image> images = imageService.getAllImages();
        return ResponseEntity.ok(images);
    }

    /**
     * 특정 ID의 이미지를 조회합니다.
     * @param id 조회할 이미지의 ID
     * @return 이미지 정보
     */
    @Operation(summary = "특정 이미지 조회", description = "ID를 사용하여 특정 이미지 정보를 조회합니다.")
    @GetMapping("/{id}")
    public ResponseEntity<Image> getImageById(@PathVariable UUID id) {
        Image image = imageService.getImageById(id);
        return ResponseEntity.ok(image);
    }

    /**
     * 특정 ID의 이미지 정보를 수정합니다.
     * @param id 수정할 이미지의 ID
     * @param request 수정할 이미지 정보
     * @return 수정된 이미지 정보
     */
    @Operation(summary = "이미지 정보 수정", description = "ID를 사용하여 특정 이미지 정보를 수정합니다.")
    @PutMapping("/{id}")
    public ResponseEntity<Image> updateImage(@PathVariable UUID id, @Valid @RequestBody ImageRequest request) {
        Image updatedImage = imageService.updateImage(id, request);
        return ResponseEntity.ok(updatedImage);
    }

    /**
     * 특정 ID의 이미지를 삭제합니다.
     * @param id 삭제할 이미지의 ID
     * @return 응답 없음
     */
    @Operation(summary = "이미지 삭제", description = "ID를 사용하여 특정 이미지 정보를 삭제합니다.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteImage(@PathVariable UUID id) {
        imageService.deleteImage(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * 선택한 이미지들에 맞춰 AI 쇼츠 대본을 생성합니다.
     * @param request 스타일 요청 목록 (필수: [ENTERTAINMENT, INFORMATION, EMPATHY, HEALING])
     * @return 생성된 대본 리스트
     */
    @Operation(summary = "AI 쇼츠 대본 생성", description = "선택한 이미지들에 맞춰 AI 대본을 생성합니다.")
    @PostMapping("/script")
    public ResponseEntity<List<ScriptResponse>> generateScript(@RequestBody ScriptRequest request) {
        List<ScriptResponse> list = imageEnrichmentService.generateScripts(request);
        return ResponseEntity.ok(list);
    }
}
