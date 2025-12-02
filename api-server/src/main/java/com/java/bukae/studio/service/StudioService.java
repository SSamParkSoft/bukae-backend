package com.java.bukae.studio.service;

import com.java.bukae.product.service.ProductService;
import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.StudioJobRequest;
import com.java.bukae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.dto.StudioTaskMessage;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.event.StudioJobStatusChangedEvent;
import com.java.bukae.studio.repository.StudioJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StudioService {

    private final StudioJobRepository studioJobRepository;
    private final ProductService productService;
    private final RabbitTemplate rabbitTemplate;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String autoCreateRoutingKey;

    private static final UUID DUMMY_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");
    /**
     * 영상 생성 작업을 요청하고 DB에 저장한 뒤, 메시지 큐로 작업을 발행합니다.
     */
    @Transactional
    public StudioJob createStudioJob(StudioJobRequest request) {
        log.info("영상 생성 요청 수신 - Type: {}", request.getJobType());

        // 1. 상품 존재 여부 검증
        productService.getProductById(request.getProductId());

        // 2. 요청 타입에 따른 엔티티 생성 (다형성 처리)
        StudioJob job = buildJobEntity(request, DUMMY_USER_ID);

        // 3. DB 저장
        StudioJob savedJob = studioJobRepository.save(job);
        log.info("영상 작업 DB 저장 완료 - JobID: {}", savedJob.getId());

        // 4. RabbitMQ 메시지 발행
        publishStudioJobTask(savedJob, request);

        return savedJob;
    }

    /**
     * 요청 DTO의 타입에 따라 적절한 StudioJob 엔티티를 생성합니다.
     */
    private StudioJob buildJobEntity(StudioJobRequest request, UUID userId) {
        StudioJob.StudioJobBuilder builder = StudioJob.builder()
                .userId(userId)
                .jobType(request.getJobType())
                .status(StudioJobStatus.PENDING); // 초기 상태는 대기중

        // 구체적인 요청 타입에 따라 데이터 매핑
        if (request instanceof AutoCreateJobRequest autoReq) {
            if (autoReq.getImageScriptPairs() == null || autoReq.getImageScriptPairs().isEmpty()) {
                throw new IllegalArgumentException("자동 생성 요청 시 이미지-스크립트 데이터는 필수입니다.");
            }
            builder.imageScriptPairs(autoReq.getImageScriptPairs());
        } else {
            throw new IllegalArgumentException("지원하지 않는 작업 유형입니다: " + request.getJobType());
        }

        return builder.build();
    }

    /**
     * RabbitMQ로 작업 메시지를 발행합니다. Map 대신 DTO를 사용합니다.
     */
    private void publishStudioJobTask(StudioJob job, StudioJobRequest request) {
        // 공통 메시지 정보 설정
        StudioTaskMessage message = StudioTaskMessage.builder()
                .jobId(job.getId().toString())
                .userId(job.getUserId().toString())
                .productId(request.getProductId().toString())
                .jobType(job.getJobType().name())
                .build();

        // 타입별 라우팅 키 및 데이터 설정
        if (request instanceof AutoCreateJobRequest autoReq) {
            message.setImageScriptPairs(autoReq.getImageScriptPairs());

            rabbitTemplate.convertAndSend(exchangeName, autoCreateRoutingKey, message);
            log.info("RabbitMQ 메시지 발행 완료 - Queue: {}, JobID: {}", autoCreateRoutingKey, job.getId());
        } else {
            log.warn("메시지 큐 발행 실패 - 알 수 없는 작업 유형: {}", job.getJobType());
        }
    }

    /**
     * 작업 ID로 작업 정보를 조회합니다.
     */
    @Transactional(readOnly = true)
    public StudioJob getStudioJobById(UUID jobId) {
        return studioJobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("해당 ID의 영상 작업을 찾을 수 없습니다: " + jobId));
    }

    /**
     * 작업 상태를 업데이트합니다. (Worker에서 호출)
     * 상태 변경 후 이벤트를 발행하여 알림 전송 및 후속 작업(Video 생성)을 트리거합니다.
     */
    @Transactional
    public StudioJob updateStudioJobStatus(UUID jobId, StudioJobStatusUpdateRequest request) {
        StudioJob job = getStudioJobById(jobId);

        log.info("작업 상태 업데이트 요청 - JobID: {}, Status: {}", jobId, request.getStatus());

        job.setStatus(request.getStatus());

        if (request.getProgressDetail() != null) {
            job.setProgressDetail(request.getProgressDetail());
        }
        if (request.getErrorMessage() != null) {
            job.setErrorMessage(request.getErrorMessage());
            log.error("작업 중 오류 발생 - JobID: {}, Error: {}", jobId, request.getErrorMessage());
        }
        if (request.getResultVideoUrl() != null) {
            job.setResultVideoUrl(request.getResultVideoUrl());
        }

        StudioJob updatedJob = studioJobRepository.save(job);

        eventPublisher.publishEvent(new StudioJobStatusChangedEvent(updatedJob));

        return updatedJob;
    }
}