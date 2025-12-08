package com.java.bukae.video.service;

import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.Video;
import com.java.bukae.video.repository.VideoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class VideoService {

    private final VideoRepository videoRepository;

    /**
     * 비디오 생성 (스튜디오 작업 결과)
     */
    @Transactional
    public void createVideo(String title, String url, UUID studioJobId) {
        Video video = Video.builder()
                .title(title)
                .url(url)
                .studioJobId(studioJobId)
                .build();
        videoRepository.save(video);
    }

    @Transactional(readOnly = true)
    public VideoResponse getVideoById(UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found with id: " + videoId));
        return VideoResponse.from(video);
    }

    @Transactional(readOnly = true)
    public List<VideoResponse> getAllVideos() {
        return videoRepository.findAll().stream()
                .map(VideoResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional
    public void deleteVideo(UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found with id: " + videoId));
        videoRepository.delete(video);
    }
}