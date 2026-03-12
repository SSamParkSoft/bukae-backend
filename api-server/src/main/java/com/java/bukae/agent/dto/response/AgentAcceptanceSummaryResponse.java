package com.java.bukae.agent.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "에이전트 운영 acceptance 요약")
public class AgentAcceptanceSummaryResponse {

    @Schema(description = "요약 생성 시각")
    private LocalDateTime generatedAt;

    @Schema(description = "전체 run 수")
    private long totalRuns;

    @Schema(description = "terminal 상태로 수렴한 run 수")
    private long terminalRuns;

    @Schema(description = "terminal convergence 비율(%)")
    private double terminalConvergenceRate;

    @Schema(description = "recovery가 한 번 이상 발생한 run 수")
    private long recoveryRunCount;

    @Schema(description = "recovery 후 성공적으로 완료된 run 수")
    private long successfulRecoveryRuns;

    @Schema(description = "recovery success 비율(%)")
    private double recoverySuccessRate;

    @Schema(description = "recovery exhausted로 실패한 run 수")
    private long recoveryExhaustedCount;

    @Schema(description = "human approval 이벤트 수")
    private long approvalCount;

    @Schema(description = "반복 질문으로 집계된 approval 수")
    private long repeatedQuestionCount;

    @Schema(description = "repeat-question 비율(%)")
    private double repeatQuestionRate;

    @Schema(description = "job당 median turn 수")
    private double medianTurns;

    @Schema(description = "critical claim safety fail 수")
    private long criticalClaimSafetyFailCount;

    @Schema(description = "metric별 threshold/passed 요약")
    private Map<String, Object> checks;
}
