package com.java.bukae.studio.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.controller.docs.StudioMetaControllerDocs;
import com.java.bukae.studio.dto.request.StudioMetaRequest;
import com.java.bukae.studio.dto.response.CreateDescriptionResponse;
import com.java.bukae.studio.dto.response.CreateHashtagsResponse;
import com.java.bukae.studio.dto.response.CreateTitleResponse;
import com.java.bukae.studio.service.StudioMetaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/v1/studio/meta")
@RequiredArgsConstructor
public class StudioMetaController implements StudioMetaControllerDocs {

    private final StudioMetaService studioMetaService;

    @Override
    @PostMapping("/titles")
    public ResponseEntity<CreateTitleResponse> createTitle(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody StudioMetaRequest request) {
        log.info("🎯 [API] 제목 생성 - User: {}, ScriptLen: {}", userPrincipal.getId(), request.script().length());
        return ResponseEntity.ok(studioMetaService.createVideoTitle(userPrincipal.getId(), request));
    }

    @Override
    @PostMapping("/descriptions")
    public ResponseEntity<CreateDescriptionResponse> createDescription(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody StudioMetaRequest request) {
        log.info("📝 [API] 상세설명 생성 - User: {}", userPrincipal.getId());
        return ResponseEntity.ok(studioMetaService.createVideoDescription(userPrincipal.getId(), request));
    }

    @Override
    @PostMapping("/hashtags")
    public ResponseEntity<CreateHashtagsResponse> createHashtags(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody StudioMetaRequest request) {
        log.info("🏷️ [API] 해시태그 생성 - User: {}", userPrincipal.getId());
        return ResponseEntity.ok(studioMetaService.createVideoHashtags(userPrincipal.getId(), request));
    }
}
