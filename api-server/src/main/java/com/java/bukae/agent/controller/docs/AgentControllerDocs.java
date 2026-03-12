package com.java.bukae.agent.controller.docs;

import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.dto.response.AgentAcceptanceSummaryResponse;
import com.java.bukae.agent.dto.response.AgentJobResponse;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

/**
 * [에이전트 제어 API 명세]
 * <p>
 * 영상/상품 소싱, 분석 파이프라인 트리거 및 실시간 스트리밍(SSE) 관련 명세입니다.
 * </p>
 */
@Tag(name = "Agent - Pipeline", description = "BUKAE 크리에이티브 디렉터 에이전트 소싱/분석 파이프라인 제어 및 로그 스트리밍 API")
public interface AgentControllerDocs {

    @Operation(summary = "에이전트 소싱 및 분석 작업 생성 (비동기)", description = """
            프론트엔드에서 수집한 벤치마킹 영상 및 상품 URL을 백엔드 비동기 워커(Ray)로 전달하여 작업을 시작합니다.
            <br>
            <h3>⏳ 처리 흐름 (Workflow)</h3>
            <ol>
                <li>URL 및 추가 텍스트를 담아 POST 요청을 보냅니다.</li>
                <li>즉시 <code>200 OK</code>와 함께 고유한 <code>jobId</code>가 발급됩니다.</li>
                <li>실제 데이터 병합, 다운로드, AI 분석은 백그라운드 Worker에서 진행됩니다.</li>
                <li>발급받은 <code>jobId</code>를 이용해 <b>subscribeAgentLogEvents (SSE)</b> API를 곧바로 호출하여 진행 상황을 스트리밍 받으세요.</li>
            </ol>
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "작업 생성 성공 및 큐 등록 완료", content = @Content(schema = @Schema(implementation = AgentJobResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 URL 형식 또는 필수 파라미터 누락", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "401", description = "인증 실패 (토큰 만료 등)", content = @Content(schema = @Schema(hidden = true)))
    })
    ResponseEntity<AgentJobResponse> createAgentJob(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal principal,
            @Parameter(description = "에이전트 분석 의뢰 페이로드", required = true) @RequestBody AgentJobCreateRequest request);

    @Operation(summary = "에이전트 진행 상황 실시간 구독 (SSE)", description = """
                        백그라운드에서 실행중인 작업의 진행 경과(로그)를 **Server-Sent Events (SSE)** 방식으로 실시간 응답받습니다.
                        <br>
                        <h3>🔗 프론트엔드 연동 가이드 (EventSource)</h3>
                        <pre>
            <code>const eventSource = new EventSource(`/api/v1/agent/jobs/${jobId}/events`);

            // 1. 최초 접속 시그널 수신
            eventSource.addEventListener("connect", (e) => {
                const data = JSON.parse(e.data); // { stage: 'INIT', message: '...' }
            });

            // 2. 실시간 로깅 수신 (stage: SOURCING, ANALYZING 등)
            eventSource.addEventListener("log", (e) => {
                const logData = JSON.parse(e.data);
                console.log(`[${logData.stage}] ${logData.timestamp}: ${logData.message}`);
            });

            // 3. 브라우저/Nginx 커넥션 타임아웃 방지용 핑 (30초 간격)
            eventSource.addEventListener("keep-alive", (e) => {
                // 무시해도 무방합니다. (연결 유지용)
            });

            // 4. 에러 혹은 연결 종료 처리
            eventSource.onerror = (error) => {
                eventSource.close();
            };</code></pre>
                        <br>
                        <h3>⚠️ 주의사항</h3>
                        <ul>
                            <li>해당 요청은 짧은 HTTP Req/Res가 아닌 <b>오래 유지되는 스트림 연결(Keep-Alive)</b>입니다.</li>
                            <li>응답의 <code>Content-Type</code>은 <code>text/event-stream</code>을 따릅니다.</li>
                            <li>작업이 <code>COMPLETED</code> 혹은 <code>FAILED</code> 단계에 도달하면 프론트엔드에서 명시적으로 <code>eventSource.close()</code>를 호출하여 연결을 해제해주세요.</li>
                        </ul>
                        """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "SSE 스트림 연결 성공 (text/event-stream)"),
            @ApiResponse(responseCode = "401", description = "인증 에러", content = @Content(schema = @Schema(hidden = true)))
    })
    ResponseEntity<SseEmitter> subscribeAgentLogEvents(
            @Parameter(description = "구독할 에이전트 작업 ID (UUID)", required = true) @PathVariable("jobId") UUID jobId,
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal principal);

    @Operation(summary = "에이전트 acceptance 지표 요약", description = """
            현재 운영 중인 에이전트의 acceptance 지표를 반환합니다.
            <br>
            terminal convergence, repeat-question rate, median turns, claim safety fail count 등을 확인할 수 있습니다.
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "acceptance 지표 조회 성공",
                    content = @Content(schema = @Schema(implementation = AgentAcceptanceSummaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 에러", content = @Content(schema = @Schema(hidden = true)))
    })
    ResponseEntity<AgentAcceptanceSummaryResponse> getAcceptanceSummary(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal principal);
}
