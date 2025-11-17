package com.java.bookae.studio.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bookae.studio.dto.StudioJobRequest;
import com.java.bookae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bookae.studio.entity.JobType;
import com.java.bookae.studio.entity.StudioJob;
import com.java.bookae.studio.entity.StudioJobStatus;
import com.java.bookae.studio.event.StudioJobStatusChangedEvent;
import com.java.bookae.studio.repository.StudioJobRepository;
import com.java.bookae.video.entity.Video;
import com.java.bookae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StudioService {

    private final StudioJobRepository studioJobRepository;
    private final VideoService videoService;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.routing.key.auto_edit_uploaded_video}")
    private String autoEditRoutingKey;

    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String autoCreateRoutingKey;

    @Transactional
    public StudioJob createStudioJob(StudioJobRequest request) {
        validateRequest(request);

        Video video = videoService.getVideoById(request.getVideoId());

        StudioJob job = StudioJob.builder()
                .video(video)
                .jobType(request.getJobType())
                .productInfo(request.getProductInfo())
                .status(StudioJobStatus.PENDING)
                .build();

        // Set source URLs based on job type
        if (request.getJobType() == JobType.AUTO_EDIT_UPLOADED_VIDEO) {
            job.setSourceVideoUrl(request.getSourceVideoUrl());
        } else if (request.getJobType() == JobType.AUTO_CREATE_VIDEO_FROM_DATA) {
            job.setSourceImageUrls(request.getSourceImageUrls());
        }

        StudioJob savedJob = studioJobRepository.save(job);

        publishStudioJobTask(savedJob);

        return savedJob;
    }

    private void validateRequest(StudioJobRequest request) {
        if (request.getJobType() == JobType.AUTO_EDIT_UPLOADED_VIDEO &&
                (request.getSourceVideoUrl() == null || request.getSourceVideoUrl().isBlank())) {
            throw new IllegalArgumentException("Source video URL is required for AUTO_EDIT_UPLOADED_VIDEO job type.");
        }
        if (request.getJobType() == JobType.AUTO_CREATE_VIDEO_FROM_DATA &&
                (request.getSourceImageUrls() == null || request.getSourceImageUrls().isEmpty())) {
            throw new IllegalArgumentException("Source image URLs are required for AUTO_CREATE_VIDEO_FROM_DATA job type.");
        }
    }

    private void publishStudioJobTask(StudioJob job) {
        Map<String, Object> taskRequest = new HashMap<>();
        taskRequest.put("jobId", job.getId().toString());
        taskRequest.put("jobType", job.getJobType().name());
        taskRequest.put("productInfo", job.getProductInfo());

        String routingKey;
        if (job.getJobType() == JobType.AUTO_EDIT_UPLOADED_VIDEO) {
            taskRequest.put("sourceVideoUrl", job.getSourceVideoUrl());
            routingKey = autoEditRoutingKey;
        } else if (job.getJobType() == JobType.AUTO_CREATE_VIDEO_FROM_DATA) {
            taskRequest.put("sourceImageUrls", job.getSourceImageUrls());
            routingKey = autoCreateRoutingKey;
        } else {
            throw new IllegalStateException("Unknown job type: " + job.getJobType());
        }

        rabbitTemplate.convertAndSend(exchangeName, routingKey, taskRequest);
    }

    public StudioJob getStudioJobById(UUID jobId) {
        return studioJobRepository.findById(jobId)
                .orElseThrow(() -> new RuntimeException("StudioJob not found with id: " + jobId));
    }

    @Transactional
    public StudioJob updateStudioJobStatus(UUID jobId, StudioJobStatusUpdateRequest request) {
        StudioJob job = getStudioJobById(jobId);
        
        job.setStatus(request.getStatus());
        if (request.getProgressDetail() != null) {
            job.setProgressDetail(request.getProgressDetail());
        }
        if (request.getErrorMessage() != null) {
            job.setErrorMessage(request.getErrorMessage());
        }
        if (request.getResultVideoUrl() != null) {
            job.setResultVideoUrl(request.getResultVideoUrl());
        }

        StudioJob updatedJob = studioJobRepository.save(job);

        eventPublisher.publishEvent(new StudioJobStatusChangedEvent(updatedJob));

        return updatedJob;
    }
}
