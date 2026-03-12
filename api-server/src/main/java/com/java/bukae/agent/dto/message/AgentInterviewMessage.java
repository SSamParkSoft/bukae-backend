package com.java.bukae.agent.dto.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

/**
 * Spring Boot -> 파이썬 AI 워커 (agent.interview.queue) 방향으로
 * 랭그래프 재개(Resume)를 위해 날려보내는 RabbitMQ 메시지 페이로드
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentInterviewMessage implements Serializable {

    private String message_id;
    private UUID job_id; // 파이썬 측과 맞추기 위해 snake_case 연동 (또는 Jackson 속성 지정)
    private long state_version;
    private long command_version;
    private String workflow_version;
    private String trigger_type;
    private String answer;
    private Object state_snapshot;

}
