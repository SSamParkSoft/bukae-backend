package com.java.bukae.studio.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.controller.docs.TitleControllerDocs;
import com.java.bukae.studio.dto.CreateTitleRequest;
import com.java.bukae.studio.dto.CreateTitleResponse;
import com.java.bukae.studio.service.TitleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/v1/studio/titles")
@RequiredArgsConstructor
public class TitleController implements TitleControllerDocs {

    private final TitleService titleService;

    @Override
    @PostMapping
    public ResponseEntity<CreateTitleResponse> createTitle(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody CreateTitleRequest request
    ) {
        log.info("📝 [API] AI 제목 생성 요청 - User: {}, ScriptLen: {}",
                userPrincipal.getId(), request.script().length());

        CreateTitleResponse response = titleService.createVideoTitle(
                userPrincipal.getId(),
                request.productDescription(),
                request.script()
        );

        return ResponseEntity.ok(response);
    }
}