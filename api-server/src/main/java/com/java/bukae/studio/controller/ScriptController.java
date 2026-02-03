package com.java.bukae.studio.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.controller.docs.ScriptControllerDocs;
import com.java.bukae.studio.dto.script.FilmingScriptRequest;
import com.java.bukae.studio.dto.script.FilmingScriptResponse;
import com.java.bukae.studio.dto.script.ScriptRequest;
import com.java.bukae.studio.dto.script.ScriptResponse;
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
    @PostMapping
    public ResponseEntity<List<ScriptResponse>> generateScript(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody ScriptRequest request) {
        log.info("[API] 대본 생성 요청 - User: {}, Topic: {}", userPrincipal.getId(), request.getProduct().title());

        List<ScriptResponse> response = scriptService.generateScript(userPrincipal.getId(), request);

        return ResponseEntity.ok(response);
    }

    @PostMapping("/filming")
    public ResponseEntity<List<FilmingScriptResponse>> generateFilmingScript(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @Valid @RequestBody FilmingScriptRequest request) {
        log.info("[API] 촬영 가이드 대본 생성 요청 - User: {}, Topic: {}", userPrincipal.getId(), request.getProduct().title());

        List<FilmingScriptResponse> response = scriptService.generateFilmingScript(userPrincipal.getId(), request);

        return ResponseEntity.ok(response);
    }
}