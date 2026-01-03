package com.java.bukae.studio.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.event.StudioJobCreatedEvent;
import com.java.bukae.studio.event.StudioJobStatusChangedEvent;
import com.java.bukae.studio.repository.StudioJobRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StudioServiceTest {

    @Mock
    private StudioJobRepository studioJobRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private StudioService studioService;

    // ========================================================================================
    // [ACID] 트랜잭션 원자성 및 정합성 검증 (Atomicity & Consistency)
    // 분산 시스템 연동(이벤트 발행) 실패 시, 로컬 DB 트랜잭션도 반드시 롤백되어야
    // 시스템 간 데이터 불일치(Inconsistency)를 방지할 수 있습니다.
    // ========================================================================================

    @Test
    @DisplayName("[ACID] 작업 생성 후 이벤트 발행 중 예외 발생 시, 전체 로직이 실패하여 트랜잭션 롤백을 유도해야 한다")
    void createStudioJob_shouldFail_whenEventPublishFails() {
        // given
        UUID userId = UUID.randomUUID();
        AutoCreateJobRequest request = new AutoCreateJobRequest();
        request.setJobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA);

        // DB 저장은 성공한다고 가정
        given(studioJobRepository.save(any(StudioJob.class))).willAnswer(i -> i.getArgument(0));

        // CRITICAL: 이벤트 발행 시 런타임 예외 발생 (예: Message Broker Connection Refused)
        doThrow(new RuntimeException("Message Broker Error"))
                .when(eventPublisher).publishEvent(any(StudioJobCreatedEvent.class));

        // when & then
        // 예외가 그대로 전파되어야 @Transactional에 의해 롤백됨을 보장
        assertThatThrownBy(() -> studioService.createStudioJob(userId, request))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Message Broker Error");
    }

    // ========================================================================================
    // [LIFECYCLE] 작업 생명주기 및 엣지 케이스 (Lifecycle & Edge Cases)
    // 상태 전이 과정에서 발생할 수 있는 비정상적인 흐름을 방어합니다.
    // ========================================================================================

    @Test
    @DisplayName("작업 생성 시 DB 저장 및 이벤트 트리거가 정상 수행된다")
    void createStudioJob_shouldSuccess_whenNormal() {
        // given
        UUID userId = UUID.randomUUID();
        AutoCreateJobRequest request = new AutoCreateJobRequest();
        request.setJobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA);

        given(studioJobRepository.save(any(StudioJob.class))).willAnswer(i -> i.getArgument(0));

        // when
        StudioJob job = studioService.createStudioJob(userId, request);

        // then
        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.PENDING);
        verify(eventPublisher).publishEvent(any(StudioJobCreatedEvent.class));
    }

    @Test
    @DisplayName("상태 전이: PENDING -> COMPLETED (처리 과정 생략) 케이스도 허용하며 정상이벤트를 발행한다")
    void updateStudioJobStatus_shouldAllow_fromPendingToCompleted() {
        // given
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().status(StudioJobStatus.PENDING).build();

        // 바로 완료 처리 (예: 캐시된 결과 반환)
        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                .status(StudioJobStatus.COMPLETED)
                .resultVideoUrl("http://cdn.com/cached.mp4")
                .build();

        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

        // when
        studioService.updateStudioJobStatus(jobId, request);

        // then
        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.COMPLETED);
        // 상태 변경 이벤트 발행 (중요: 소비자가 완료 사실을 알아야 함)
        verify(eventPublisher).publishEvent(any(StudioJobStatusChangedEvent.class));
    }

    @Test
    @DisplayName("[Edge Case] 워커가 에러 메시지 없이 실패(FAILED) 처리를 요청해도 시스템은 중단되지 않아야 한다")
    void updateStudioJobStatus_shouldHandleGracefully_whenFailureMessageMissing() {
        // given
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().status(StudioJobStatus.PROCESSING).build();

        // 에러 메시지 누락 (Worker Bug Simulation)
        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                .status(StudioJobStatus.FAILED)
                .errorMessage(null)
                .build();

        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

        // when
        // 예외가 발생하지 않아야 함 (Robustness)
        studioService.updateStudioJobStatus(jobId, request);

        // then
        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.FAILED);
        // 상세 에러가 없더라도 상태는 FAILED로 변경되어야 함
    }

    // ========================================================================================
    // [IDEMPOTENCY] 멱등성 및 무결성 가드 (Integrity Guards)
    // ========================================================================================

    @Test
    @DisplayName("멱등성: 이미 최종 상태(COMPLETED)인 작업은 추가 업데이트를 무시하여 상태 오염을 방지한다")
    void updateStudioJobStatus_shouldIgnore_whenAlreadyTerminal() {
        // given
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().status(StudioJobStatus.COMPLETED).build();

        // 뒤늦게 도착한 실패 메시지
        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                .status(StudioJobStatus.FAILED)
                .errorMessage("Late Message")
                .build();

        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

        // when
        studioService.updateStudioJobStatus(jobId, request);

        // then
        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.COMPLETED); // 유지
        verify(eventPublisher, never()).publishEvent(any()); // 이벤트 스팸 방지
    }

    @Test
    @DisplayName("무결성: 결과 URL 없는 완료 요청은 치명적 오류로 간주하고 예외를 던진다")
    void updateStudioJobStatus_shouldThrow_whenResultMissing() {
        // given
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().status(StudioJobStatus.PROCESSING).build();

        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                .status(StudioJobStatus.COMPLETED)
                .resultVideoUrl(null) // MISSING URL
                .build();

        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

        // when & then
        assertThatThrownBy(() -> studioService.updateStudioJobStatus(jobId, request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    @DisplayName("[보안] 타인의 작업에 접근 시도 시 즉시 차단(ACCESS_DENIED)한다")
    void getStudioJob_shouldThrow_whenOwnerMismatch() {
        // given
        UUID ownerId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().userId(ownerId).build();

        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

        // when & then
        assertThatThrownBy(() -> studioService.getStudioJob(jobId, attackerId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);
    }
}
