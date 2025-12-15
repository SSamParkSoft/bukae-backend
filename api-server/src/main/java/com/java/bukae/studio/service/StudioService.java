package com.java.bukae.studio.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.StudioJobRequest;
import com.java.bukae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.event.StudioJobCreatedEvent;
import com.java.bukae.studio.event.StudioJobStatusChangedEvent;
import com.java.bukae.studio.repository.StudioJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StudioService {

    private final StudioJobRepository studioJobRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * [Step 1] 작업 생성 요청 -> DB 저장 -> 생성 이벤트 발행
     */
    @Transactional
    public StudioJob createStudioJob(UUID userId, StudioJobRequest request) {
        log.info("🎬 영상 생성 요청 - User: {}, Type: {}", userId, request.getJobType());

        // 1. 엔티티 생성
        StudioJob job = buildJobEntity(request, userId);

        // 2. DB 저장
        StudioJob savedJob = studioJobRepository.save(job);

        // 3. 이벤트 발행 (트랜잭션 커밋 후 비동기 리스너가 MQ 발송)
        eventPublisher.publishEvent(new StudioJobCreatedEvent(savedJob, request));

        return savedJob;
    }

    /**
     * [Step 2] 작업 조회 (소유권 검증 포함)
     */
    @Transactional(readOnly = true)
    public StudioJob getStudioJob(UUID jobId, UUID userId) {
        StudioJob job = getStudioJobInternal(jobId);

        // 소유권 검증
        if (!job.getUserId().equals(userId)) {
            log.warn("🚨 타인 작업 접근 차단 - User: {}, Job: {}", userId, jobId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        return job;
    }

    /**
     * [Step 3] 작업 상태 업데이트 (RabbitMQ Listener 에서 호출)
     * 리턴 타입을 void로 변경하여 "반환값 미사용" 경고 해결
     */
    @Transactional
    public void updateStudioJobStatus(UUID jobId, StudioJobStatusUpdateRequest request) {
        StudioJob job = getStudioJobInternal(jobId);

        log.info("🔄 작업 상태 업데이트 - JobID: {}, Status: {}", jobId, request.getStatus());

        // 상태 변경 (엔티티 메서드 활용)
        switch (request.getStatus()) {
            case COMPLETED -> job.complete(request.getResultVideoUrl());
            case FAILED -> job.fail(request.getErrorMessage());
            default -> {
                job.setStatus(request.getStatus());
                if (request.getProgressDetail() != null) {
                    job.setProgressDetail(request.getProgressDetail());
                }
            }
        }

        // Dirty Checking 으로 자동 저장되지만, 명시적으로 save 호출 (이벤트 발행용 객체 확정)
        StudioJob updatedJob = studioJobRepository.save(job);

        // 상태 변경 이벤트 발행
        eventPublisher.publishEvent(new StudioJobStatusChangedEvent(updatedJob));

        // return 문 제거됨
    }

    // ================= [Private Helpers] =================

    private StudioJob getStudioJobInternal(UUID jobId) {
        return studioJobRepository.findById(jobId)
                .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));
    }

    private StudioJob buildJobEntity(StudioJobRequest request, UUID userId) {
        StudioJob.StudioJobBuilder builder = StudioJob.builder()
                .userId(userId)
                .jobType(request.getJobType())
                .status(StudioJobStatus.PENDING);

        if (request instanceof AutoCreateJobRequest autoReq) {
            builder.requestPayload(autoReq.getEncodingRequest());
        } else {
            throw new BusinessException(ErrorCode.INVALID_TYPE_VALUE);
        }
        return builder.build();
    }
}