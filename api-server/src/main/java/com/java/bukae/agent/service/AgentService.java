package com.java.bukae.agent.service;

import com.java.bukae.agent.dto.AgentJobResponse;
import com.java.bukae.agent.dto.message.AgentInterviewMessage;
import com.java.bukae.agent.dto.AgentJobCreateRequest;
import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.repository.AgentJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    private final AgentJobRepository agentJobRepository;
    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.agent.source.routing.key}")
    private String sourceRoutingKey;

    @Value("${rabbitmq.agent.interview.routing.key}")
    private String agentInterviewRoutingKey;

    /**
     * [1. 소싱 작업 생성 (Task 1.3)]
     * 프론트엔드로부터 요청을 받아 DB에 PENDING 상태로 저장하고 워커 큐로 전송합니다.
     */
    @Transactional
    public AgentJobResponse createAgentJob(UUID userId, AgentJobCreateRequest request) {
        log.info("[AgentService] 소싱 및 분석 Job 생성 요청 수신. UserID={}", userId);

        // 1. 엔티티 생성 및 초기 상태 설정
        AgentJob newJob = AgentJob.builder()
                .userId(userId)
                .videoUrl(request.getVideoUrl())
                .productInfoUrl(request.getProductInfoUrl())
                .productInfoText(request.getProductInfoText())
                .productImageUrls(request.getProductImageUrls())
                .build();

        // 2. DB 영속성 보장 (이 시점에 UUID 채번 및 CreatedAt 생성됨)
        AgentJob savedJob = agentJobRepository.save(newJob);

        // 3. Worker가 소비할 Payload 구성 및 전송
        publishToSourceQueue(savedJob);

        log.info("[AgentService] Job 생성 완료. JobID={}", savedJob.getId());

        return AgentJobResponse.fromEntity(savedJob);
    }

    /**
     * [Epic 4 - 랭그래프 유저 답변 액션 중계기]
     * 유저의 응답을 받아 상태를 다시 ANALYZING(런타임)으로 되돌리고, RabbitMQ로 발송합니다.
     */
    @Transactional
    public void submitInterviewAnswer(UUID jobId, AgentInterviewAnswerRequest request) {

        AgentJob job = agentJobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 Job ID 입니다."));

        // 유저 답변이 허용된 상태(WAITING_USER_INTERVIEW)인지 검증
        if (job.getStatus() != JobStatus.WAITING_USER_INTERVIEW) {
            log.warn("[AgentService] 허용되지 않은 상태에서 인터뷰 응답 수신 시도: {} (Current: {})", jobId, job.getStatus());
            throw new IllegalStateException("현재 유저의 답변을 기다리는 상태가 아닙니다.");
        }

        // DB에 답변 누적 (원한다면 Append 로직을 짤 수 있으나, 현재 모델은 LangGraph가 State로 직접 추적함)
        // 일단 프론트엔드가 '분석중' 으로 표시하도록 상태 롤백
        job.updateStatus(JobStatus.ANALYZING);

        // RabbitMQ (agent.interview.queue)로 전송할 메시지 생성
        AgentInterviewMessage message = AgentInterviewMessage.builder()
                .job_id(job.getId()) // Assuming getId() returns UUID, and job_id in message is UUID
                .answer(request.getAnswer())
                .build();

        // 파이썬 워커(interview_consumer.py)가 리스닝 중인 큐로 퍼블리싱
        rabbitTemplate.convertAndSend(
                exchangeName, // Using existing exchangeName
                agentInterviewRoutingKey, // Using new routing key
                message);

        log.info("[AgentService] 💬 유저 인터뷰 응답 RabbitMQ 발행 완료 - Job: {}, Answer(length): {}",
                jobId, request.getAnswer().length());
    }

    private void publishToSourceQueue(AgentJob job) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("job_id", job.getId().toString());
            payload.put("user_id", job.getUserId().toString());
            payload.put("video_url", job.getVideoUrl());
            payload.put("product_info_url", job.getProductInfoUrl());
            payload.put("product_info_text", job.getProductInfoText());
            payload.put("product_image_urls", job.getProductImageUrls());

            rabbitTemplate.convertAndSend(exchangeName, sourceRoutingKey, payload);

            log.info("[AgentService] 소싱 메시지 RabbitMQ 발행 완료 (RoutingKey: {})", sourceRoutingKey);
        } catch (Exception e) {
            log.error("[AgentService] RabbitMQ 메시지 발행 실패! JobID={}", job.getId(), e);
            throw new RuntimeException("RabbitMQ 발송 대기 중 오류 발생", e);
        }
    }

    /**
     * [RabbitMQ Listener 전용] 파이프라인 진행 및 완료, 에러 시 상태 DB 업데이트
     */
    @Transactional
    public void updateJobResult(UUID jobId, JobStatus status, String errorMessage, String skeletonUrl, String guideUrl,
            String scriptUrl) {
        AgentJob job = agentJobRepository.findById(jobId)
                .orElse(null);

        if (job == null) {
            log.warn("[AgentService] DB 갱신 시도 중 알 수 없는 Job ID 발견: {}", jobId);
            return;
        }

        // 상태가 null이 아니면 업데이트 (부분 업데이트 허용)
        if (status != null) {
            job.updateStatus(status);
        }

        if (status == JobStatus.FAILED && errorMessage != null) {
            job.setErrorMessage(errorMessage);
        }

        if (skeletonUrl != null || guideUrl != null || scriptUrl != null) {
            Map<String, Object> resultData = job.getResultData();
            if (resultData == null) {
                resultData = new HashMap<>();
            }

            if (skeletonUrl != null)
                resultData.put("skeletonUrl", skeletonUrl);
            if (guideUrl != null)
                resultData.put("guideUrl", guideUrl);
            if (scriptUrl != null)
                resultData.put("scriptUrl", scriptUrl);

            job.setResultData(resultData);
        }

        log.info("[AgentService] Job({}) 상태 갱신 됨: {}", jobId, status != null ? status : "ONLY_JSON_MERGED");
    }

    /**
     * [4. 단건 Job 상세 조회]
     * 프론트엔드에서 최종 산출물 링크를 안전하게 가져가기 위해 사용합니다.
     */
    @Transactional(readOnly = true)
    public AgentJobResponse getAgentJob(UUID jobId, UUID userId) {
        AgentJob job = agentJobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 Job 입니다."));

        // TODO: 본인의 보드인지 검증 추가 필요
        // if (!job.getUserId().equals(userId)) throw new UnauthorizedException();

        return AgentJobResponse.fromEntity(job);
    }
}
