package com.java.bukae.studio.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.controller.docs.ScriptControllerDocs;
import com.java.bukae.studio.dto.request.AutoCreateScriptRequest;
import com.java.bukae.studio.dto.request.UserEditGuideRequest;
import com.java.bukae.studio.dto.request.UserEditScriptRequest;
import com.java.bukae.studio.dto.response.AutoCreateScriptResponse;
import com.java.bukae.studio.dto.response.UserEditGuideResponse;
import com.java.bukae.studio.dto.response.UserEditScriptResponse;
import com.java.bukae.studio.service.ScriptService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/studio/scripts")
@RequiredArgsConstructor
public class ScriptController implements ScriptControllerDocs {

    private final ScriptService scriptService;

    @Override
    @PostMapping("/auto-create")
    public ResponseEntity<List<AutoCreateScriptResponse>> generateAutoCreateScript(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody AutoCreateScriptRequest request) {
        log.info("[API] AI 자동 대본 생성 요청 - User: {}, Topic: {}", userPrincipal.getId(), request.getProduct().title());

        List<AutoCreateScriptResponse> response = scriptService.generateAutoCreateScript(userPrincipal.getId(),
                request);

        return ResponseEntity.ok(response);
    }

    @PostMapping("/user-edit/script")
    public ResponseEntity<List<UserEditScriptResponse>> generateUserEditScriptOnly(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody UserEditScriptRequest request) {
        log.info("[API] 사용자 촬영 대본(1단계) 요청 - User: {}, Topic: {}", userPrincipal.getId(), request.getProduct().title());

        List<UserEditScriptResponse> response = scriptService.generateUserEditScriptOnly(userPrincipal.getId(),
                request);

        return ResponseEntity.ok(response);
    }

    @PostMapping("/user-edit/guide")
    public ResponseEntity<List<UserEditGuideResponse>> generateUserEditGuide(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody UserEditGuideRequest request) {
        log.info("[API] 사용자 촬영 가이드(2단계) 요청 - User: {}, Topic: {}", userPrincipal.getId(), request.getProduct().title());

        List<UserEditGuideResponse> response = scriptService.generateUserEditGuide(userPrincipal.getId(), request);

        return ResponseEntity.ok(response);
    }
}
