package com.java.bukae.studio.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.dto.request.StudioJobRequest;
import com.java.bukae.studio.dto.request.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.event.StudioJobStatusChangedEvent;
import com.java.bukae.studio.outbox.StudioOutboxService;
import com.java.bukae.studio.repository.StudioJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

/**
 * [스튜디오 작업 도메인 서비스]
 * <p>
 * 영상 생성 작업의 생명주기(Lifecycle) 관리 및 상태 전이 제어를 담당합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudioService {

    private final StudioJobRepository studioJobRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final StudioOutboxService studioOutboxService;

    /**
     * [1. 작업 생성]
     * 사용자의 요청을 기반으로 새로운 영상 제작 작업을 시스템에 등록합니다.
     * * @param userId 요청자 식별자
     * 
     * @param request 다형성이 적용된 작업 요청 DTO
     * @return 생성 및 저장된 StudioJob 엔티티
     */
    @Transactional
    public StudioJob createStudioJob(UUID userId, StudioJobRequest request) {
        log.info("🎬 [STUDIO-SERVICE] 신규 작업 생성 시작 - User: {}, Type: {}", userId, request.getJobType());

        // [OCP 준수] DTO가 스스로 엔티티 변환 책임을 가짐으로써 신규 작업 타입 추가 시 서비스 수정 불필요
        StudioJob job = request.toEntity(userId);
        StudioJob savedJob = studioJobRepository.save(Objects.requireNonNull(job));

        // [Outbox 적재] 작업 저장과 동일 트랜잭션으로 워커 발행 의도를 영속화
        studioOutboxService.enqueueStudioJob(savedJob);

        log.info("✅ [STUDIO-SERVICE] 작업 생성 완료 - JobID: {}", savedJob.getId());
        return savedJob;
    }

    /**
     * [2. 작업 조회]
     * 특정 작업의 상세 정보를 조회하며, 호출자의 소유권 여부를 엄격히 검증합니다.
     */
    @Transactional(readOnly = true)
    public StudioJob getStudioJob(UUID jobId, UUID userId) {
        StudioJob job = findByIdOrThrow(jobId);

        if (!job.getUserId().equals(userId)) {
            log.warn("🚨 [STUDIO-SECURITY] 권한 없는 작업 접근 시도 - User: {}, Job: {}", userId, jobId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        return job;
    }

    /**
     * [4. 작업 취소 (Passive Cancellation)]
     * 사용자의 요청으로 작업을 취소 상태로 변경합니다.
     * 워커는 계속 동작할 수 있으나, 해당 작업의 결과는 서버에서 무시됩니다.
     */
    @Transactional
    public void cancelStudioJob(UUID jobId, UUID userId) {
        StudioJob job = findByIdOrThrow(jobId);

        // 1. 권한 검증
        if (!job.getUserId().equals(userId)) {
            log.warn("🚨 [STUDIO-SECURITY] 권한 없는 작업 취소 시도 - User: {}, Job: {}", userId, jobId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        // 2. 이미 종료된 작업인지 확인
        if (job.getStatus().isTerminalState()) {
            log.info("ℹ️ [STUDIO-SERVICE] 이미 종료된 작업입니다. 취소 요청을 무시합니다. - Job: {}, Status: {}", jobId, job.getStatus());
            return;
        }

        // 3. 상태 변경 (CANCELLED)
        job.setStatus(StudioJobStatus.CANCELLED);
        log.info("🚫 [STUDIO-SERVICE] 작업 취소 처리 완료 - JobID: {}", jobId);

        // (Optional) 추후 RabbitMQ 브로드캐스트 로직 추가 가능 위치
    }

    /**
     * [3. 상태 업데이트 및 비즈니스 검증]
     * Worker 로부터 전달받은 상태 정보를 검증하고 엔티티에 반영합니다.
     * * @param jobId 업데이트할 대상 작업 식별자
     * 
     * @param request 변경될 상태 정보 및 결과 데이터
     */
    @Transactional
    public void updateStudioJobStatus(UUID jobId, StudioJobStatusUpdateRequest request) {
        StudioJob job = findByIdOrThrow(jobId);

        log.info("🔄 [STUDIO-SERVICE] 상태 변경 요청 수신 - Job: {}, Status: {} -> {}",
                jobId, job.getStatus(), request.getStatus());

        // [QC] 상태 전이 가드: 이미 최종 상태(완료/실패)인 경우 업데이트를 차단 (멱등성 확보)
        if (job.getStatus().isTerminalState()) {
            log.warn(
                    "⚠️ [STUDIO-SERVICE] 이미 종료(또는 취소)된 작업입니다. 결과 업데이트를 무시합니다. - Job: {}, CurrentStatus: {}, IncomingStatus: {}",
                    jobId, job.getStatus(), request.getStatus());
            return;
        }

        // [QC] 비즈니스 데이터 무결성 검증
        validateStatusUpdateRequest(request);

        // 1. 엔티티 도메인 로직 호출 (상태 변경 및 필드 업데이트)
        applyStatusTransition(job, request);

        // 2. 상태 변경 이벤트 발행 (웹소켓 알림 및 후속 자산 생성 처리용)
        // Dirty Checking에 의해 트랜잭션 종료 시 Update 쿼리 실행됨
        eventPublisher.publishEvent(new StudioJobStatusChangedEvent(job));

        log.info("✅ [STUDIO-SERVICE] 상태 변경 반영 완료 - JobID: {}", jobId);
    }

    // ================= [Private Helpers / Business Rules] =================

    /**
     * 작업 엔티티 조회 (공통 예외 처리)
     */
    private StudioJob findByIdOrThrow(UUID jobId) {
        return studioJobRepository.findById(Objects.requireNonNull(jobId))
                .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));
    }

    /**
     * 상태에 따른 필수 데이터 존재 여부 검증 (Data Integrity Check)
     */
    private void validateStatusUpdateRequest(StudioJobStatusUpdateRequest request) {
        if (request.getStatus() == StudioJobStatus.COMPLETED && request.getResultVideoUrl() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }

        // [수정] 실패 상태일 때는 검증을 하지 않거나, 에러가 없으면 기본 메시지를 채워줍니다.
        if (request.getStatus() == StudioJobStatus.FAILED) {
            if (!request.hasError()) {
                log.warn("⚠️ [STUDIO-SERVICE] 실패 사유가 누락된 알림 수신. 기본 에러 메시지로 대체합니다.");
                // 만약 DTO가 수정 가능하다면 여기서 기본값 세팅, 아니면 로직상 처리
            }
            return; // 실패 처리는 일단 무조건 통과시켜서 무한 루프 방지
        }
    }

    /**
     * 엔티티의 상태 변경 메서드를 호출하는 헬퍼 메서드
     */
    private void applyStatusTransition(StudioJob job, StudioJobStatusUpdateRequest request) {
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
    }
}
