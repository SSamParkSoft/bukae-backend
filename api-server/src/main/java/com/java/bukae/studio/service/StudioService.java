package com.java.bukae.studio.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.product.service.AffiliateService;
import com.java.bukae.product.service.ProductService;
import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.CreateTitleResponse;
import com.java.bukae.studio.dto.StudioJobRequest;
import com.java.bukae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.event.StudioJobStatusChangedEvent;
import com.java.bukae.studio.repository.StudioJobRepository;
import com.java.bukae.video.entity.VideoCounter;
import com.java.bukae.video.repository.VideoCounterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 영상 제작 스튜디오의 핵심 비즈니스 로직을 담당하는 서비스입니다.
 * <p>
 * 주요 기능:
 * <ul>
 * <li>영상 생성 요청 접수 및 DB 저장</li>
 * <li>파트너스 수익 링크 자동 변환 및 주입</li>
 * <li>RabbitMQ를 통한 Python Worker 작업 위임 (Celery 프로토콜)</li>
 * <li>작업 상태 업데이트 및 이벤트 발행</li>
 * <li>AI 기반 영상 제목 및 설명 자동 생성</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudioService {

    private final StudioJobRepository studioJobRepository;
    private final ProductService productService;
    private final RabbitTemplate rabbitTemplate;
    private final ApplicationEventPublisher eventPublisher;

    // 외부 서비스 의존성
    private final AffiliateService affiliateService;
    private final GeminiClient geminiClient;
    private final VideoCounterRepository videoCounterRepository;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String workerRoutingKey;

    // TODO: 추후 Spring Security의 @AuthenticationPrincipal을 통해 실제 유저 ID를 주입받아야 함
    private static final UUID DUMMY_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    /**
     * 영상 생성 작업을 요청하고 DB에 저장한 뒤, 비동기 처리를 위해 메시지 큐로 작업을 발행합니다.
     * 저장 전, 수익화 링크(파트너스)가 없는 경우 자동으로 변환을 시도합니다.
     *
     * @param request 영상 생성 요청 정보 (유형별 서브클래스)
     * @return DB에 저장된 초기 상태(PENDING)의 StudioJob 엔티티
     * @throws IllegalArgumentException 지원하지 않는 작업 유형이거나 데이터가 유효하지 않은 경우
     */
    @Transactional
    public StudioJob createStudioJob(StudioJobRequest request) {
        log.info("🎬 영상 생성 요청 수신 - Type: {}", request.getJobType());

        // 1. 상품 존재 여부 검증 (존재하지 않으면 예외 발생)
        productService.getProductById(request.getProductId());

        // 2. 파트너스 링크 자동 변환 및 주입
        // 유저가 수익 링크를 직접 입력하지 않은 경우, 서버가 자동으로 생성하여 DTO에 주입합니다.
        if (request instanceof AutoCreateJobRequest autoReq) {
            processAffiliateLink(autoReq);
        }

        // 3. 엔티티 생성 및 저장 (Pending 상태)
        StudioJob job = buildJobEntity(request, DUMMY_USER_ID);
        StudioJob savedJob = studioJobRepository.save(job);

        log.info("✅ 영상 작업 DB 저장 완료 - JobID: {}", savedJob.getId());

        // 4. RabbitMQ 메시지 발행 (Worker로 전송)
        publishToWorker(savedJob, request);

        return savedJob;
    }

    /**
     * 요청 내의 메타데이터를 분석하여 원본 URL을 파트너스 수익 링크로 변환합니다.
     * 변환된 링크는 요청 객체(DTO) 내부에 갱신됩니다.
     *
     * @param request 자동 영상 생성 요청 객체
     */
    private void processAffiliateLink(AutoCreateJobRequest request) {
        VideoEncodingRequestDto payload = request.getEncodingRequest();
        MetadataDto meta = payload.metadata();

        if (meta == null) return;

        try {
            // 쇼핑몰 타입 파싱 (기본값: COUPANG)
            ShoppingMall mall = ShoppingMall.COUPANG;
            if (meta.mallType() != null && !meta.mallType().isBlank()) {
                try {
                    mall = ShoppingMall.valueOf(meta.mallType());
                } catch (IllegalArgumentException e) {
                    log.warn("지원하지 않는 쇼핑몰 타입입니다: {}. 기본 로직을 수행합니다.", meta.mallType());
                }
            }

            // 링크 변환 서비스 호출
            String finalLink = affiliateService.generateAffiliateLink(
                    meta.originalUrl(),
                    meta.partnersLink(),
                    mall
            );

            MetadataDto newMeta = meta.toBuilder()
                    .partnersLink(finalLink)
                    .build();

            VideoEncodingRequestDto newPayload = payload.toBuilder()
                    .metadata(newMeta)
                    .build();

            // 요청 객체 업데이트
            request.setEncodingRequest(newPayload);
            log.info("🔗 파트너스 링크 처리 완료: {}", finalLink);

        } catch (Exception e) {
            log.warn("⚠️ 파트너스 링크 변환 중 오류 발생 (원본 데이터 유지): {}", e.getMessage());
        }
    }

    /**
     * 요청 DTO를 기반으로 StudioJob 엔티티를 빌드합니다.
     *
     * @param request 영상 생성 요청 DTO
     * @param userId  요청한 유저의 ID
     * @return 생성된 StudioJob 엔티티
     */
    private StudioJob buildJobEntity(StudioJobRequest request, UUID userId) {
        StudioJob.StudioJobBuilder builder = StudioJob.builder()
                .userId(userId)
                .jobType(request.getJobType())
                .status(StudioJobStatus.PENDING);

        if (request instanceof AutoCreateJobRequest autoReq) {
            // 변환된 링크가 포함된 최종 DTO를 JSON 형태로 저장
            builder.requestPayload(autoReq.getEncodingRequest());
        } else {
            throw new IllegalArgumentException("지원하지 않는 작업 유형입니다: " + request.getJobType());
        }

        return builder.build();
    }

    /**
     * RabbitMQ를 통해 Python Worker에게 작업 메시지를 발행합니다.
     * Celery 표준 프로토콜(v2)인 [args, kwargs, embed] 리스트 포맷을 준수합니다.
     *
     * @param job     DB에 저장된 작업 엔티티
     * @param request 영상 생성 요청 DTO
     */
    private void publishToWorker(StudioJob job, StudioJobRequest request) {
        if (request instanceof AutoCreateJobRequest autoReq) {

            // 1. Payload 생성
            VideoEncodingRequestDto payload = createWorkerPayload(job, autoReq);

            // 2. Celery Protocol 포맷팅
            List<Object> celeryMessageBody = List.of(
                    List.of(payload), // args
                    Map.of(),         // kwargs
                    Map.of()          // embed
            );

            // 3. 전송
            rabbitTemplate.convertAndSend(exchangeName, workerRoutingKey, celeryMessageBody, message -> {
                message.getMessageProperties().setHeader("task", "tasks.process_video");
                message.getMessageProperties().setHeader("id", job.getId().toString());
                message.getMessageProperties().setContentType("application/json");
                message.getMessageProperties().setContentEncoding("utf-8");
                return message;
            });

            log.info("🚀 RabbitMQ 메시지 발행 완료 - JobID: {}", payload.videoId());
        } else {
            log.warn("⚠️ 메시지 큐 발행 실패 - 알 수 없는 작업 유형: {}", job.getJobType());
        }
    }

    /**
     * Worker 에게 보낼 Payload 객체를 생성합니다.
     * 기존 요청 데이터에서 VideoID만 DB의 StudioJob ID로 교체합니다.
     */
    private VideoEncodingRequestDto createWorkerPayload(StudioJob job, AutoCreateJobRequest request) {
        VideoEncodingRequestDto originalDto = request.getEncodingRequest();

        // toBuilder()를 쓰면 생성자 파라미터를 일일이 나열할 필요가 없습니다!
        return originalDto.toBuilder()
                .videoId(job.getId().toString()) // ID만 덮어쓰기
                .build();
    }

    /**
     * 작업 ID로 엔티티를 조회합니다.
     *
     * @param jobId 조회할 작업의 UUID
     * @return StudioJob 엔티티
     * @throws IllegalArgumentException 해당 ID의 작업이 존재하지 않을 경우
     */
    @Transactional(readOnly = true)
    public StudioJob getStudioJobById(UUID jobId) {
        return studioJobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("해당 ID의 영상 작업을 찾을 수 없습니다: " + jobId));
    }

    /**
     * [Worker 전용] 작업 상태를 업데이트합니다.
     * 진행률, 에러 메시지, 결과 URL 등을 갱신하고 상태 변경 이벤트를 발행합니다.
     *
     * @param jobId   대상 작업 ID
     * @param request 상태 업데이트 요청 정보
     * @return 업데이트된 StudioJob 엔티티
     */
    @Transactional
    public StudioJob updateStudioJobStatus(UUID jobId, StudioJobStatusUpdateRequest request) {
        StudioJob job = getStudioJobById(jobId);

        log.info("🔄 작업 상태 업데이트 요청 - JobID: {}, Status: {}", jobId, request.getStatus());

        job.setStatus(request.getStatus());

        if (request.getProgressDetail() != null) {
            job.setProgressDetail(request.getProgressDetail());
        }
        if (request.getErrorMessage() != null) {
            job.setErrorMessage(request.getErrorMessage());
            log.error("❌ 작업 중 오류 발생 - JobID: {}, Error: {}", jobId, request.getErrorMessage());
        }
        if (request.getResultVideoUrl() != null) {
            job.setResultVideoUrl(request.getResultVideoUrl());
        }

        StudioJob updatedJob = studioJobRepository.save(job);

        // 상태 변경 이벤트 발행 (웹소켓 알림, Video 엔티티 생성 등 후속 처리 트리거)
        eventPublisher.publishEvent(new StudioJobStatusChangedEvent(updatedJob));

        return updatedJob;
    }

    /**
     * AI를 이용하여 어그로성 영상 제목과 맞춤형 설명을 생성합니다.
     * 사용자의 현재 영상 제작 개수를 기반으로 "프로필 링크 N번"과 같은 설명을 자동 생성합니다.
     *
     * @param userId             요청 유저 ID (UUID)
     * @param productDescription 상품 설명
     * @param script             영상 대본
     * @return 생성된 제목과 설명이 담긴 응답 객체
     */
    @Transactional(readOnly = true)
    public CreateTitleResponse createVideoTitle(UUID userId, String productDescription, String script) {

        // 1. [AI] Gemini를 호출하여 제목 생성
        String generatedTitle = geminiClient.generateVideoTitle(productDescription, script);

        // 2. [DB] 현재 유저의 영상 개수 조회 (없으면 0 반환)
        Long currentCount = videoCounterRepository.findById(userId)
                .map(VideoCounter::getCount)
                .orElse(0L);

        // 3. [Logic] 이번 영상의 예상 순번 계산 (현재 개수 + 1)
        long nextSequence = currentCount + 1;

        // 4. [Format] 설명 문구 생성 (순번 포함)
        String generatedDescription = String.format("자세한 정보는 프로필 링크 %d번을 참고해주세요", nextSequence);

        log.info("✨ AI 제목/설명 생성 완료 - User: {}, NextSeq: {}", userId, nextSequence);

        return new CreateTitleResponse(generatedTitle, generatedDescription);
    }
}