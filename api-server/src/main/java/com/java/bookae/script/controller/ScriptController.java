package com.java.bookae.script.controller;

import com.java.bookae.script.dto.ScriptRequest;
import com.java.bookae.script.dto.ScriptResponse;
import com.java.bookae.script.entity.Script;
import com.java.bookae.script.service.ScriptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "Script API", description = "영상 스크립트 생성 API")
@RestController
@RequestMapping("/api/v1/scripts")
@RequiredArgsConstructor
public class ScriptController {

    private final ScriptService scriptService;
    private static final Logger logger = LoggerFactory.getLogger(ScriptController.class);

    @Operation(summary = "신규 스크립트 생성 요청", description = "상품 URL을 받아 영상 스크립트 생성을 비동기적으로 요청합니다.")
    @PostMapping
    public ResponseEntity<Script> createScriptJob(@Valid @RequestBody ScriptRequest request) {
        logger.info(">> 신규 스크립트 생성 요청 수신: productUrl={}", request.getProductUrl());
        Script newScript = scriptService.createScriptJob(request);
        logger.info("<< 신규 스크립트 생성 작업 생성 완료: scriptId={}", newScript.getId());
        return new ResponseEntity<>(newScript, HttpStatus.ACCEPTED);
    }

    @Operation(summary = "스크립트 조회", description = "Script ID를 사용하여 생성된 스크립트의 현재 상태와 내용을 조회합니다.")
    @GetMapping("/{scriptId}")
    public ResponseEntity<Script> getScript(@PathVariable UUID scriptId) {
        logger.info(">> 스크립트 조회 요청 수신: scriptId={}", scriptId);
        Script script = scriptService.getScriptById(scriptId);
        logger.info("<< 스크립트 조회 완료: scriptId={}, status={}", script.getId(), script.getStatus());
        return ResponseEntity.ok(script);
    }

    @Operation(summary = "스크립트 상태 업데이트 (내부용)", description = "Worker가 스크립트의 상태를 업데이트할 때 사용하는 내부 API입니다.")
    @PutMapping("/{scriptId}/status")
    public ResponseEntity<ScriptResponse> updateScriptStatus(@PathVariable UUID scriptId, @RequestBody com.java.bookae.script.dto.ScriptStatusUpdateRequest request) {
        logger.info(">> 스크립트 상태 업데이트 요청 수신: scriptId={}, status={}", scriptId, request.getStatus());
        ScriptResponse updatedScript = scriptService.updateScriptStatus(scriptId, request);
        logger.info("<< 스크립트 상태 업데이트 완료: scriptId={}, status={}", updatedScript.getId(), updatedScript.getStatus());
        return ResponseEntity.ok(updatedScript);
    }
}
