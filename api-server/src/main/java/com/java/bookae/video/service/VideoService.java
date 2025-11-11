package com.java.bookae.video.service;

import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.video.dto.VideoRequest;
import com.java.bookae.video.entity.Video;
import com.java.bookae.video.repository.VideoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VideoService {

    private final VideoRepository videoRepository;

    @Transactional
    public Video createVideo(VideoRequest request) {
        Video video = new Video();
        video.setVideoName(request.getVideoName());
        video.setDescription(request.getDescription());
        return videoRepository.save(video);
    }

    public Video getVideoById(UUID videoId) {
        return videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found with id: " + videoId));
    }

    public Page<Video> getAllVideos(Pageable pageable) {
        return videoRepository.findAll(pageable);
    }

    @Transactional
    public Video updateVideo(UUID videoId, VideoRequest request) {
        Video video = getVideoById(videoId);
        video.setVideoName(request.getVideoName());
        video.setDescription(request.getDescription());
        return videoRepository.save(video);
    }

    @Transactional
    public void deleteVideo(UUID videoId) {
        Video video = getVideoById(videoId);
        videoRepository.delete(video);
    }
}
