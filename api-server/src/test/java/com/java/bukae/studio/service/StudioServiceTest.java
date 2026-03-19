package com.java.bukae.studio.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.dto.request.AutoCreateJobRequest;
import com.java.bukae.studio.dto.request.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.event.StudioJobStatusChangedEvent;
import com.java.bukae.studio.outbox.StudioOutboxService;
import com.java.bukae.studio.repository.StudioJobRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * <h2>StudioService 단위 테스트</h2>
 * <p>
 * 영상 생성 작업(StudioJob)의 생명주기를 관리하는 비즈니스 로직을 검증합니다.
 * </p>
 * <ul>
 * <li><b>ACID 트랜잭션</b>: 이벤트 발행 실패 시 롤백 여부 검증</li>
 * <li><b>상태 전이(Lifecycle)</b>: PENDING -> PROCESSING -> COMPLETED/FAILED 흐름
 * 검증</li>
 * <li><b>보안(Security)</b>: 작업 소유자 검증 로직</li>
 * <li><b>멱등성(Idempotency)</b>: 이미 종료된 작업에 대한 중복 업데이트 방지</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class StudioServiceTest {

        @Mock
        private StudioJobRepository studioJobRepository;

        @Mock
        private ApplicationEventPublisher eventPublisher;

        @Mock
        private StudioOutboxService studioOutboxService;

        @InjectMocks
        private StudioService studioService;

        @Nested
        @DisplayName("Create Method Tests")
        class CreateMethodTest {

                @Test
                @DisplayName("createStudioJob_shouldSuccess_whenValidRequest: 정상 요청 시 작업이 생성되고 outbox에 적재된다")
                void createStudioJob_shouldSuccess_whenValidRequest() {
                        // given
                        UUID userId = UUID.randomUUID();
                        AutoCreateJobRequest request = new AutoCreateJobRequest();
                        request.setJobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA);

                        given(studioJobRepository.save(any(StudioJob.class)))
                                        .willAnswer(invocation -> invocation.getArgument(0, StudioJob.class));

                        // when
                        StudioJob result = studioService.createStudioJob(userId, request);

                        // then
                        assertThat(result.getStatus()).isEqualTo(StudioJobStatus.PENDING);
                        verify(studioOutboxService).enqueueStudioJob(result);
                        verifyNoInteractions(eventPublisher);
                }

                @Test
                @DisplayName("createStudioJob_shouldSuccess_whenUserEditRequest: 사용자 편집 요청 시에도 작업이 생성된다")
                void createStudioJob_shouldSuccess_whenUserEditRequest() {
                        // given
                        UUID userId = UUID.randomUUID();
                        // UserEditJobRequest 사용 (import 필요할 수 있음)
                        com.java.bukae.studio.dto.request.UserEditJobRequest request = new com.java.bukae.studio.dto.request.UserEditJobRequest();
                        request.setJobType(JobType.USER_EDIT_VIDEO);

                        given(studioJobRepository.save(any(StudioJob.class)))
                                        .willAnswer(invocation -> invocation.getArgument(0, StudioJob.class));

                        // when
                        StudioJob result = studioService.createStudioJob(userId, request);

                        // then
                        assertThat(result.getJobType()).isEqualTo(JobType.USER_EDIT_VIDEO);
                        assertThat(result.getStatus()).isEqualTo(StudioJobStatus.PENDING);
                        verify(studioOutboxService).enqueueStudioJob(result);
                        verifyNoInteractions(eventPublisher);
                }

                @Test
                @DisplayName("createStudioJob_shouldRollback_whenOutboxEnqueueFails: outbox 적재 실패 시 예외가 전파된다")
                void createStudioJob_shouldRollback_whenOutboxEnqueueFails() {
                        // given
                        UUID userId = UUID.randomUUID();
                        AutoCreateJobRequest request = new AutoCreateJobRequest();
                        request.setJobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA);

                        given(studioJobRepository.save(any(StudioJob.class)))
                                        .willAnswer(invocation -> invocation.getArgument(0, StudioJob.class));

                        doThrow(new RuntimeException("Outbox Error"))
                                        .when(studioOutboxService)
                                        .enqueueStudioJob(any(StudioJob.class));

                        // when & then
                        assertThatThrownBy(() -> studioService.createStudioJob(userId, request))
                                        .isInstanceOf(RuntimeException.class)
                                        .hasMessage("Outbox Error");
                }
        }

        @Nested
        @DisplayName("Get Method Tests")
        class GetMethodTest {

                @Test
                @DisplayName("getStudioJob_shouldReturnJob_whenOwnerMatches: 소유자가 일치하면 작업을 반환한다")
                void getStudioJob_shouldReturnJob_whenOwnerMatches() {
                        // given
                        UUID userId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.PENDING);

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        StudioJob result = studioService.getStudioJob(jobId, userId);

                        // then
                        assertThat(result).isNotNull();
                        assertThat(result.getId()).isEqualTo(jobId);
                }

                @Test
                @DisplayName("getStudioJob_shouldThrowAccessDenied_whenOwnerMismatch: 소유자가 불일치하면 예외가 발생한다")
                void getStudioJob_shouldThrowAccessDenied_whenOwnerMismatch() {
                        // given
                        UUID ownerId = UUID.randomUUID();
                        UUID strangerId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, ownerId, StudioJobStatus.PENDING);

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when & then
                        assertThatThrownBy(() -> studioService.getStudioJob(jobId, strangerId))
                                        .isInstanceOf(BusinessException.class)
                                        .extracting("errorCode")
                                        .isEqualTo(ErrorCode.ACCESS_DENIED);
                }

                @Test
                @DisplayName("getStudioJob_shouldThrowNotFound_whenJobNotExists: 작업이 존재하지 않으면 예외가 발생한다")
                void getStudioJob_shouldThrowNotFound_whenJobNotExists() {
                        // given
                        UUID userId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.empty());

                        // when & then
                        assertThatThrownBy(() -> studioService.getStudioJob(jobId, userId))
                                        .isInstanceOf(BusinessException.class)
                                        .extracting("errorCode")
                                        .isEqualTo(ErrorCode.JOB_NOT_FOUND);
                }
        }

        @Nested
        @DisplayName("Cancel Method Tests")
        class CancelMethodTest {

                @Test
                @DisplayName("cancelStudioJob_shouldUpdateStatus_whenJobIsInProgress: 진행 중 작업은 CANCELLED로 전환된다")
                void cancelStudioJob_shouldUpdateStatus_whenJobIsInProgress() {
                        // given
                        UUID userId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.PROCESSING);

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        studioService.cancelStudioJob(jobId, userId);

                        // then
                        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.CANCELLED);
                        verifyNoInteractions(eventPublisher);
                        verifyNoInteractions(studioOutboxService);
                }

                @Test
                @DisplayName("cancelStudioJob_shouldIgnore_whenJobAlreadyTerminal: 이미 종료된 작업은 취소 요청을 무시한다")
                void cancelStudioJob_shouldIgnore_whenJobAlreadyTerminal() {
                        // given
                        UUID userId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.COMPLETED);

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        studioService.cancelStudioJob(jobId, userId);

                        // then
                        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.COMPLETED);
                        verifyNoInteractions(eventPublisher);
                        verifyNoInteractions(studioOutboxService);
                }

                @Test
                @DisplayName("cancelStudioJob_shouldThrowAccessDenied_whenOwnerMismatch: 소유자가 아니면 취소할 수 없다")
                void cancelStudioJob_shouldThrowAccessDenied_whenOwnerMismatch() {
                        // given
                        UUID ownerId = UUID.randomUUID();
                        UUID strangerId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, ownerId, StudioJobStatus.PROCESSING);

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when & then
                        assertThatThrownBy(() -> studioService.cancelStudioJob(jobId, strangerId))
                                        .isInstanceOf(BusinessException.class)
                                        .extracting("errorCode")
                                        .isEqualTo(ErrorCode.ACCESS_DENIED);
                }
        }

        @Nested
        @DisplayName("Update Status Method Tests")
        class UpdateStatusTest {

                @Test
                @DisplayName("updateStudioJobStatus_shouldUpdate_whenTransitionValid: 유효한 상태 전이는 성공하고 이벤트가 발행된다")
                void updateStudioJobStatus_shouldUpdate_whenTransitionValid() {
                        // given
                        UUID jobId = UUID.randomUUID();
                        UUID userId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.PENDING);

                        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                                        .status(StudioJobStatus.COMPLETED)
                                        .resultVideoUrl("https://cdn.com/video.mp4")
                                        .build();

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        studioService.updateStudioJobStatus(jobId, request);

                        // then
                        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.COMPLETED);
                        verify(eventPublisher).publishEvent(any(StudioJobStatusChangedEvent.class));
                }

                @Test
                @DisplayName("updateStudioJobStatus_shouldIgnore_whenAlreadyTerminal: 이미 종료된 작업은 업데이트를 무시한다 (멱등성)")
                void updateStudioJobStatus_shouldIgnore_whenAlreadyTerminal() {
                        // given
                        UUID jobId = UUID.randomUUID();
                        UUID userId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.COMPLETED);

                        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                                        .status(StudioJobStatus.FAILED)
                                        .errorMessage("Late Message")
                                        .build();

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        studioService.updateStudioJobStatus(jobId, request);

                        // then
                        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.COMPLETED);
                        verify(eventPublisher, never()).publishEvent(any(ApplicationEvent.class));
                }

                @Test
                @DisplayName("updateStudioJobStatus_shouldIgnore_whenJobCancelled: 취소된 작업에 대한 후속 업데이트는 무시한다")
                void updateStudioJobStatus_shouldIgnore_whenJobCancelled() {
                        // given
                        UUID jobId = UUID.randomUUID();
                        UUID userId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.CANCELLED);

                        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                                        .status(StudioJobStatus.COMPLETED)
                                        .resultVideoUrl("https://cdn.com/video.mp4")
                                        .build();

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        studioService.updateStudioJobStatus(jobId, request);

                        // then
                        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.CANCELLED);
                        verify(eventPublisher, never()).publishEvent(any(ApplicationEvent.class));
                }

                @Test
                @DisplayName("updateStudioJobStatus_shouldThrow_whenResultUrlMissing: 완료 처리에 결과 URL이 없으면 예외가 발생한다")
                void updateStudioJobStatus_shouldThrow_whenResultUrlMissing() {
                        // given
                        UUID jobId = UUID.randomUUID();
                        UUID userId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.PROCESSING);

                        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                                        .status(StudioJobStatus.COMPLETED)
                                        .resultVideoUrl(null) // 결과 URL 누락
                                        .build();

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when & then
                        assertThatThrownBy(() -> studioService.updateStudioJobStatus(jobId, request))
                                        .isInstanceOf(BusinessException.class)
                                        .extracting("errorCode")
                                        .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
                }

                @Test
                @DisplayName("updateStudioJobStatus_shouldHandle_whenFailureMessageMissing: 실패 처리에 메시지가 없어도 정상 처리된다")
                void updateStudioJobStatus_shouldHandle_whenFailureMessageMissing() {
                        // given
                        UUID jobId = UUID.randomUUID();
                        UUID userId = UUID.randomUUID();
                        StudioJob job = createJob(jobId, userId, StudioJobStatus.PROCESSING);

                        StudioJobStatusUpdateRequest request = StudioJobStatusUpdateRequest.builder()
                                        .status(StudioJobStatus.FAILED)
                                        .errorMessage(null) // 에러 메시지 없음
                                        .build();

                        given(studioJobRepository.findById(jobId)).willReturn(Optional.of(job));

                        // when
                        studioService.updateStudioJobStatus(jobId, request);

                        // then
                        assertThat(job.getStatus()).isEqualTo(StudioJobStatus.FAILED);
                }
        }

        // ========================================================================================
        // Test Helper
        // ========================================================================================

        private StudioJob createJob(UUID jobId, UUID userId, StudioJobStatus status) {
                return StudioJob.builder()
                                .id(jobId)
                                .userId(userId)
                                .jobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA)
                                .status(status)
                                .build();
        }
}
