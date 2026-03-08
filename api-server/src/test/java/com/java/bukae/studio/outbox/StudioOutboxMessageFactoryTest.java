package com.java.bukae.studio.outbox;

import com.java.bukae.common.outbox.model.OutboxMessageCommand;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.dto.request.AutoCreateJobRequest;
import com.java.bukae.studio.dto.request.UserEditJobRequest;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class StudioOutboxMessageFactoryTest {

    private StudioOutboxMessageFactory studioOutboxMessageFactory;

    private final String exchangeName = "test-exchange";
    private final String routingKey = "test-routing-key";

    @BeforeEach
    void setUp() {
        studioOutboxMessageFactory = new StudioOutboxMessageFactory();
        ReflectionTestUtils.setField(studioOutboxMessageFactory, "exchangeName", exchangeName);
        ReflectionTestUtils.setField(studioOutboxMessageFactory, "autoCreateRoutingKey", routingKey);
    }

    @Test
    @DisplayName("AutoCreateJobRequest가 주어지면 Celery 호환 메시지가 생성된다")
    void buildJobRequest_AutoCreate() {
        UUID jobId = UUID.randomUUID();
        VideoEncodingRequestDto encodingRequest = VideoEncodingRequestDto.builder().build();
        AutoCreateJobRequest request = new AutoCreateJobRequest();
        request.setEncodingRequest(encodingRequest);

        StudioJob job = StudioJob.builder()
                .id(jobId)
                .jobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA)
                .requestPayload(request.getEncodingRequest())
                .build();

        OutboxMessageCommand command = studioOutboxMessageFactory.buildJobRequest(job);

        assertThat(command.exchangeName()).isEqualTo(exchangeName);
        assertThat(command.routingKey()).isEqualTo(routingKey);
        assertThat(command.payload()).isInstanceOf(List.class);
        assertThat(((List<?>) command.payload())).hasSize(3);
        assertThat(command.headers()).containsEntry("task", "tasks.process_auto_video");
    }

    @Test
    @DisplayName("UserEditJobRequest가 주어지면 동일한 규칙으로 메시지가 생성된다")
    void buildJobRequest_UserEdit() {
        UUID jobId = UUID.randomUUID();
        VideoEncodingRequestDto encodingRequest = VideoEncodingRequestDto.builder().build();
        UserEditJobRequest request = new UserEditJobRequest();
        request.setEncodingRequest(encodingRequest);

        StudioJob job = StudioJob.builder()
                .id(jobId)
                .jobType(JobType.USER_EDIT_VIDEO)
                .requestPayload(request.getEncodingRequest())
                .build();

        OutboxMessageCommand command = studioOutboxMessageFactory.buildJobRequest(job);

        assertThat(command.routingKey()).isEqualTo(routingKey);
        assertThat(command.payload()).isInstanceOf(List.class);
        assertThat(command.headers()).containsEntry("task", "tasks.process_user_video");
    }
}
