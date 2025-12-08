package com.java.bukae.studio.service;

import com.java.bukae.product.service.ProductService;
import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.StudioJobRequest;
import com.java.bukae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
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

    // Worker의 Queue와 바인딩된 Routing Key ('spring_in' 등으로 설정되어 있어야 함)
    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String workerRoutingKey;

    private static final UUID DUMMY_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    /**
     * 영상 생성 작업을 요청하고 DB에 저장한 뒤, 메시지 큐로 작업을 발행합니다.
     */
    @Transactional
    public StudioJob createStudioJob(StudioJobRequest request) {
        log.info("영상 생성 요청 수신 - Type: {}", request.getJobType());

        // 1. 상품 존재 여부 검증
        productService.getProductById(request.getProductId());

        // 2. 엔티티 생성 및 저장 (Pending 상태)
        StudioJob job = buildJobEntity(request, DUMMY_USER_ID);
        StudioJob savedJob = studioJobRepository.save(job);

        log.info("영상 작업 DB 저장 완료 - JobID: {}", savedJob.getId());

        // 3. RabbitMQ 메시지 발행 (Worker로 전송)
        publishToWorker(savedJob, request);

        return savedJob;
    }

    private StudioJob buildJobEntity(StudioJobRequest request, UUID userId) {
        StudioJob.StudioJobBuilder builder = StudioJob.builder()
                .userId(userId)
                .jobType(request.getJobType())
                .status(StudioJobStatus.PENDING);

        if (request instanceof AutoCreateJobRequest autoReq) {
            // 참고: 엔티티에 JSON 데이터를 저장할 필드(requestPayload)가 있다고 가정
            // JPA Converter나 @JdbcTypeCode(SqlTypes.JSON) 등을 사용하여 객체를 JSON 문자열로 저장 권장
            // 여기서는 로직 흐름만 표현합니다.
            builder.requestPayload(autoReq.getEncodingRequest());
        } else {
            throw new IllegalArgumentException("지원하지 않는 작업 유형입니다: " + request.getJobType());
        }

        return builder.build();
    }

    private void publishToWorker(StudioJob job, StudioJobRequest request) {
        if (request instanceof AutoCreateJobRequest autoReq) {
            VideoEncodingRequestDto originalDto = autoReq.getEncodingRequest();

            VideoEncodingRequestDto payload = new VideoEncodingRequestDto(
                    job.getId().toString(), // ★ 핵심: UUID 주입
                    originalDto.videoTitle(),
                    originalDto.renderSettings(),
                    originalDto.audio(),
                    originalDto.scenes(),
                    originalDto.metadata()
            );

            // 3. RabbitMQ 전송
            // Celery는 'application/json' 헤더를 기대하므로 RabbitTemplate 설정 확인 필요
            rabbitTemplate.convertAndSend(exchangeName, workerRoutingKey, payload);

            log.info("RabbitMQ 메시지 발행 완료 - RoutingKey: {}, PayloadID: {}", workerRoutingKey, payload.videoId());
        } else {
            log.warn("메시지 큐 발행 실패 - 알 수 없는 작업 유형: {}", job.getJobType());
        }
    }

    @Transactional(readOnly = true)
    public StudioJob getStudioJobById(UUID jobId) {
        return studioJobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("해당 ID의 영상 작업을 찾을 수 없습니다: " + jobId));
    }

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