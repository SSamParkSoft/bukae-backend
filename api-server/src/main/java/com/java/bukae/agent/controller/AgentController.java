package com.java.bukae.agent.controller;

import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.dto.response.AgentAcceptanceSummaryResponse;
import com.java.bukae.agent.dto.response.AgentJobResponse;
import com.java.bukae.agent.service.AgentAcceptanceMetricsService;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.sse.AgentSseSessionRegistry;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.java.bukae.agent.controller.docs.AgentControllerDocs;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agent/jobs")
@RequiredArgsConstructor
public class AgentController implements AgentControllerDocs {

    private final AgentService agentService;
    private final AgentAcceptanceMetricsService agentAcceptanceMetricsService;
    private final AgentSseSessionRegistry sseSessionRegistry;

    /**
     * [단방향 스트림 구독 (SSE) - 실시간 로그 수신]
     */
    @GetMapping(value = "/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> subscribeAgentLogEvents(
            @PathVariable("jobId") UUID jobId,
            @AuthenticationPrincipal UserPrincipal principal) {
        agentService.validateJobOwnership(jobId, principal.getId());

        // Emitter 생성 및 매니저에 등록
        SseEmitter emitter = sseSessionRegistry.connect(jobId);

        // Nginx 등 리버스 프록시 환경에서 SSE 스트림이 버퍼링되어 지연되거나
        // 타임아웃으로 끊기는 현상을 방지하기 위해 버퍼링 강제 우회 헤더 삽입
        return ResponseEntity.ok()
                .header("X-Accel-Buffering", "no")
                .header("Cache-Control", "no-cache")
                .body(emitter);
    }

    /**
     * [에이전트 소싱 및 분석 작업 생성]
     */
    @PostMapping
    public ResponseEntity<AgentJobResponse> createAgentJob(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AgentJobCreateRequest request) {

        AgentJobResponse response = agentService.createAgentJob(principal.getId(), request);

        return ResponseEntity.ok(response);
    }

    /**
     * [에이전트 인터뷰 - 유저 답변 액션 제출]
     * LangGraph 상태 머신에 멈춰있는(interrupt) 워커를 재개(Resume)시키기 위함.
     */
    @PostMapping("/{jobId}/answers")
    public ResponseEntity<Void> submitInterviewAnswer(
            @PathVariable("jobId") UUID jobId,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AgentInterviewAnswerRequest request) {
        agentService.submitInterviewAnswer(jobId, principal.getId(), request);

        return ResponseEntity.ok().build();
    }

    @GetMapping("/metrics/acceptance")
    public ResponseEntity<AgentAcceptanceSummaryResponse> getAcceptanceSummary(
            @AuthenticationPrincipal UserPrincipal principal) {
        AgentAcceptanceSummaryResponse response = agentAcceptanceMetricsService.getCurrentSummary();
        return ResponseEntity.ok(response);
    }

    /**
     * [단건 Job 조회]
     * 최종 산출물 링크 등 전체 정보를 안전하게 가져오기 위함
     */
    @GetMapping("/{jobId}")
    public ResponseEntity<AgentJobResponse> getAgentJob(
            @PathVariable("jobId") UUID jobId,
            @AuthenticationPrincipal UserPrincipal principal) {

        AgentJobResponse response = agentService.getAgentJob(jobId, principal.getId());
        return ResponseEntity.ok(response);
    }
}
