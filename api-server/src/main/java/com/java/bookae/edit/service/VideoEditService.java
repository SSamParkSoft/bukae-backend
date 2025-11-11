package com.java.bookae.edit.service;

import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.video.entity.Video;
import com.java.bookae.video.service.VideoService;
import com.java.bookae.edit.entity.VideoEdit;
import com.java.bookae.edit.entity.VideoEditStatus;
import com.java.bookae.edit.repository.VideoEditRepository;
import com.java.bookae.edit.event.VideoEditStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import com.java.bookae.config.RabbitMQConfig;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;

import java.util.*;

@Service
@RequiredArgsConstructor
public class VideoEditService {

    private final VideoEditRepository videoEditRepository;
    private final VideoService videoService;
    private final RabbitTemplate rabbitTemplate;
    private final ApplicationEventPublisher eventPublisher;

    private static final String ROUTING_KEY = RabbitMQConfig.EDIT_QUEUE;

    @Transactional
    public VideoEdit createVideoEdit(UUID videoId, String rawVideoUrl, String productUrl) {
        Video video = videoService.getVideoById(videoId);

        VideoEdit videoEdit = new VideoEdit();
        videoEdit.setVideo(video);
        videoEdit.setRawVideoUrl(rawVideoUrl);
        videoEdit.setProductUrl(productUrl);
        videoEdit.setStatus(VideoEditStatus.QUEUED);

        VideoEdit savedEdit = videoEditRepository.save(videoEdit);

        Map<String, String> taskRequest = new HashMap<>();
        taskRequest.put("editId", savedEdit.getId().toString());
        taskRequest.put("rawVideoUrl", savedEdit.getRawVideoUrl());
        taskRequest.put("productUrl", savedEdit.getProductUrl());
        rabbitTemplate.convertAndSend(RabbitMQConfig.EXCHANGE, ROUTING_KEY, taskRequest);

        return savedEdit;
    }

    public VideoEdit getVideoEditById(UUID editId) {
        return videoEditRepository.findById(editId)
                .orElseThrow(() -> new ResourceNotFoundException("VideoEdit not found with id: " + editId));
    }

    public Page<VideoEdit> getVideoEditsByVideoId(UUID videoId, Pageable pageable) {
        return videoEditRepository.findByVideoId(videoId, pageable);
    }

    @Transactional
    public VideoEdit updateEditStatus(UUID editId, com.java.bookae.edit.dto.VideoEditStatusUpdateRequest request) {
        VideoEdit videoEdit = getVideoEditById(editId);
        videoEdit.setStatus(request.getStatus());
        if (request.getFinalVideoUrl() != null) {
            videoEdit.setFinalVideoUrl(request.getFinalVideoUrl());
        }
        VideoEdit updatedEdit = videoEditRepository.save(videoEdit);

        eventPublisher.publishEvent(new VideoEditStatusChangedEvent(updatedEdit));

        return updatedEdit;
    }

    @Transactional
    public VideoEdit updateEditProgress(UUID editId, com.java.bookae.edit.dto.VideoEditProgressUpdateRequest request) {
        VideoEdit videoEdit = getVideoEditById(editId);
        videoEdit.setStatus(request.getStatus());
        if (request.getProgressDetail() != null) {
            videoEdit.setProgressDetail(request.getProgressDetail());
        }
        if (request.getFinalVideoUrl() != null) {
            videoEdit.setFinalVideoUrl(request.getFinalVideoUrl());
        }
        VideoEdit updatedEdit = videoEditRepository.save(videoEdit);

        eventPublisher.publishEvent(new VideoEditStatusChangedEvent(updatedEdit));

        return updatedEdit;
    }
}

