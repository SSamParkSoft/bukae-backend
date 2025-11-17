package com.java.bookae.studio.service;

import com.java.bookae.product.service.ProductService;
import com.java.bookae.studio.dto.StudioJobRequest;
import com.java.bookae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bookae.studio.entity.JobType;
import com.java.bookae.studio.entity.StudioJob;
import com.java.bookae.studio.entity.StudioJobStatus;
import com.java.bookae.studio.event.StudioJobStatusChangedEvent;
import com.java.bookae.studio.repository.StudioJobRepository;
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
    private final ProductService productService;
    private final RabbitTemplate rabbitTemplate;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String autoCreateRoutingKey;

    @Transactional
    public StudioJob createStudioJob(StudioJobRequest request) {
        validateRequest(request);
        // Ensure the product exists
        productService.getProductById(request.getProductId());

        StudioJob job = StudioJob.builder()
                .jobType(request.getJobType())
                .status(StudioJobStatus.PENDING)
                .imageScriptPairs(request.getImageScriptPairs())
                .build();

        StudioJob savedJob = studioJobRepository.save(job);

        publishStudioJobTask(savedJob, request.getProductId());

        return savedJob;
    }

    private void validateRequest(StudioJobRequest request) {
        if (request.getJobType() == JobType.AUTO_CREATE_VIDEO_FROM_DATA &&
                (request.getImageScriptPairs() == null || request.getImageScriptPairs().isEmpty())) {
            throw new IllegalArgumentException("Image-script pairs are required for AUTO_CREATE_VIDEO_FROM_DATA job type.");
        }
    }

    private void publishStudioJobTask(StudioJob job, UUID productId) {
        Map<String, Object> taskRequest = new HashMap<>();
        taskRequest.put("jobId", job.getId().toString());
        taskRequest.put("productId", productId.toString());
        taskRequest.put("jobType", job.getJobType().name());
        taskRequest.put("imageScriptPairs", job.getImageScriptPairs());

        if (job.getJobType() != JobType.AUTO_CREATE_VIDEO_FROM_DATA) {
            throw new IllegalStateException("Unknown job type: " + job.getJobType());
        }

        rabbitTemplate.convertAndSend(exchangeName, autoCreateRoutingKey, taskRequest);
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

        // If the job is completed, create a new Video entity
        if (request.getStatus() == StudioJobStatus.COMPLETED && request.getResultVideoUrl() != null) {
            String title = "Generated Video for Job " + job.getId();
            videoService.createVideo(title, request.getResultVideoUrl(), job.getId());
        }

        StudioJob updatedJob = studioJobRepository.save(job);

        eventPublisher.publishEvent(new StudioJobStatusChangedEvent(updatedJob));

        return updatedJob;
    }
}
