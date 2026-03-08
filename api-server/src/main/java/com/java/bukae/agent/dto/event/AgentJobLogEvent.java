package com.java.bukae.agent.dto.event;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * [프론트엔드 전송용 에이전트 로그 DTO]
 * <p>
 * SSE(Server-Sent Events)를 통해 유저 브라우저로 실시간 푸시되는 데이터 구조입니다.
 * </p>
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "SSE 실시간 로그 스트리밍을 통해 전달받는 이벤트 데이터 포맷")
public class AgentJobLogEvent {

    @Schema(description = "현재 파이프라인 진행 상태 종류 (INIT, SOURCING, ANALYZING, GENERATING 등)", example = "SOURCING")
    private String stage;

    @Schema(description = "실제 화면/콘솔에 찍힐 수 있는 친절한 메시지 텍스트", example = "📥 벤치마킹 타겟 영상을 다운로드 중입니다...")
    private String message;

    @Schema(description = "해당 로그 이벤트가 발생/발송된 시각")
    @Builder.Default
    private LocalDateTime timestamp = LocalDateTime.now();
}
