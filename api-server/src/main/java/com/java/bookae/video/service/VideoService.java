package com.java.bookae.video.service;

import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.video.entity.Video;
import com.java.bookae.video.repository.VideoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VideoService {

    private final VideoRepository videoRepository;

    /**
     * StudioJob의 결과로 새로운 비디오를 생성합니다.
     * @param title 비디오 제목
     * @param url 비디오 URL
     * @param studioJobId 비디오를 생성한 StudioJob의 ID
     * @return 생성된 비디오 엔티티
     */
    @Transactional
    public Video createVideo(String title, String url, UUID studioJobId) {
        Video video = Video.builder()
                .title(title)
                .url(url)
                .studioJobId(studioJobId)
                .build();
        return videoRepository.save(video);
    }

    @Transactional(readOnly = true)
    public Video getVideoById(UUID videoId) {
        return videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found with id: " + videoId));
    }

    @Transactional(readOnly = true)
    public List<Video> getAllVideos() {
        return videoRepository.findAll();
    }

    @Transactional
    public void deleteVideo(UUID videoId) {
        Video video = getVideoById(videoId);
        videoRepository.delete(video);
    }
}
