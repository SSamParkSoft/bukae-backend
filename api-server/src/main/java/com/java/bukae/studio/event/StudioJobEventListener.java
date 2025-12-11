package com.java.bukae.studio.event;

import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.studio.dto.StudioJobDetailResponse;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobEventListener {

    private final SimpMessagingTemplate messagingTemplate;
    private final VideoService videoService;

    /**
     * [이벤트 1] 작업 상태 변경 시 프론트엔드에 웹소켓 알림 전송
     * - RabbitMQ를 통해 Worker가 상태를 업데이트하거나, 서비스 로직에 의해 상태가 변하면 실행됩니다.
     * - 클라이언트는 '/topic/studio/jobs/{jobId}' 경로를 구독하고 있어야 합니다.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobStatusChange(StudioJobStatusChangedEvent event) {
        var studioJob = event.studioJob();
        var jobId = studioJob.getId().toString();

        // 프론트엔드 전송용 DTO 변환
        StudioJobDetailResponse response = StudioJobDetailResponse.from(studioJob);

        // 웹소켓 메시지 발행
        messagingTemplate.convertAndSend("/topic/studio/jobs/" + jobId, response);

        log.debug("📡 WebSocket 알림 전송 완료 - JobID: {}, Status: {}", jobId, studioJob.getStatus());
    }

    /**
     * [이벤트 2] 작업 완료(COMPLETED) 시 Video 엔티티 생성 (DB 이관)
     * - StudioJob은 '작업 이력'이고, Video는 '유저의 자산'입니다.
     * - 작업이 성공적으로 끝나면 결과물 정보를 Video 테이블로 저장합니다.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {
        var job = event.studioJob();

        // 1. 작업이 '성공(COMPLETED)' 했고, 결과물 URL(Supabase/S3)이 존재할 때만 실행
        if (job.getStatus() == StudioJobStatus.COMPLETED && job.getResultVideoUrl() != null) {
            log.info("🎉 작업 완료 감지! Video 자산 생성 시작 - JobID: {}", job.getId());

            try {
                // 2. 요청 Payload(JSON)에서 메타데이터 추출
                VideoEncodingRequestDto payload = job.getRequestPayload();

                // 기본값 설정
                String title = "제목 없음";
                String description = "";
                String partnersLink = null;
                ShoppingMall shoppingMall = null;

                if (payload != null) {
                    title = payload.videoTitle() != null ? payload.videoTitle() : title;
                    description = payload.description() != null ? payload.description() : "";

                    // [핵심] Metadata에서 파트너스 링크 & 쇼핑몰 정보 추출
                    MetadataDto meta = payload.metadata();
                    if (meta != null) {
                        partnersLink = meta.partnersLink();

                        // 쇼핑몰 타입 변환 (String -> Enum)
                        String mallStr = meta.mallType();
                        if (mallStr != null && !mallStr.isBlank()) {
                            try {
                                shoppingMall = ShoppingMall.valueOf(mallStr.toUpperCase());
                            } catch (IllegalArgumentException e) {
                                log.warn("⚠️ 알 수 없는 쇼핑몰 타입입니다: '{}'. (Video엔티티에 null로 저장됩니다)", mallStr);
                            }
                        }
                    }
                }

                // 3. VideoService 호출 (DB 저장 및 순번 채번 수행)
                videoService.saveVideoResult(
                        job.getUserId(),         // 유저 ID (UUID)
                        job.getId(),             // Studio Job ID (UUID)
                        job.getResultVideoUrl(), // 원본 파일 URL (fileUrl)
                        title,                   // 영상 제목
                        description,             // 영상 설명
                        partnersLink,            // 파트너스 수익 링크
                        shoppingMall             // 쇼핑몰 정보 (Enum)
                );

            } catch (Exception e) {
                // 이 단계에서 에러가 발생해도, 이미 커밋된 StudioJob 상태(COMPLETED)는 롤백되지 않습니다.
                // 따라서 로그를 남겨 운영자가 수동으로 처리하거나 확인하도록 합니다.
                log.error("❌ Video 엔티티 생성 실패 (Job ID: {}) - 데이터 확인 필요", job.getId(), e);
            }
        }
    }
}