package com.java.bukae.studio.event;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.repository.StudioJobRepository;
import com.java.bukae.video.service.VideoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudioJobStatusEventListenerTest {

    @Mock
    private StudioJobRepository studioJobRepository;

    @Mock
    private VideoService videoService;

    @Mock
    private SlackWebhookService slackWebhookService;

    @InjectMocks
    private StudioJobStatusEventListener listener;

    private StudioJob studioJob;

    @BeforeEach
    void setUp() {
        studioJob = StudioJob.builder()
                .id(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .jobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA)
                .status(StudioJobStatus.COMPLETED)
                .resultVideoUrl("https://cdn.example.com/result.mp4")
                .requestPayload(new VideoEncodingRequestDto(
                        UUID.randomUUID(),
                        "title",
                        "description",
                        1L,
                        null,
                        null,
                        java.util.List.of(),
                        new MetadataDto("https://origin.example.com", "https://partners.example.com", "COUPANG")))
                .build();
    }

    @Test
    void createVideoEntityOnComplete_marksProgressAndAlertsWhenVideoSaveFails() {
        when(studioJobRepository.findById(studioJob.getId())).thenReturn(Optional.of(studioJob));
        when(studioJobRepository.save(any(StudioJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new IllegalStateException("save failed")).when(videoService).saveVideoResult(
                any(), any(), any(), any(), any(), any(), any(), any());

        listener.createVideoEntityOnComplete(new StudioJobStatusChangedEvent(studioJob));

        ArgumentCaptor<StudioJob> jobCaptor = ArgumentCaptor.forClass(StudioJob.class);
        verify(studioJobRepository).save(jobCaptor.capture());
        verify(slackWebhookService).sendCriticalAlert(any(), any(), any());

        Map<String, Object> progressDetail = jobCaptor.getValue().getProgressDetail();
        assertThat(progressDetail).containsEntry("videoAssetCreationFailed", true);
        assertThat(progressDetail.get("videoAssetErrorMessage").toString()).contains("save failed");
    }
}
