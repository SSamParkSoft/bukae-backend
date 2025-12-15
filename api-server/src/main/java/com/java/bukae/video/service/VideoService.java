package com.java.bukae.video.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.SocialChannel;
import com.java.bukae.video.entity.Video;
import com.java.bukae.video.entity.VideoCounter;
import com.java.bukae.video.entity.VideoPost;
import com.java.bukae.video.repository.VideoCounterRepository;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.repository.VideoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoService {

    private final VideoRepository videoRepository;
    private final VideoCounterRepository videoCounterRepository;
    private final VideoPostRepository videoPostRepository;

    /**
     * Studio 작업 완료 후 생성된 영상 정보를 저장하고 유저별 시퀀스를 증가시킵니다.
     */
    @Transactional
    public void saveVideoResult(UUID userId, UUID studioJobId,
                                String fileUrl, String title, String description,
                                String partnersLink, PlatformType platformType) {

        // 1. 유저의 카운터 조회 (Pessimistic Lock 적용 권장)
        // 없을 경우 새로 생성하여 0부터 시작
        VideoCounter counter = videoCounterRepository.findByUserIdWithLock(userId)
                .orElseGet(() -> videoCounterRepository.save(
                        VideoCounter.builder().userId(userId).count(0L).build()
                ));

        // 2. 카운트 증가 및 시퀀스 획득
        counter.increase();
        Long sequence = counter.getCount();

        // 3. Video 엔티티 생성 및 저장
        Video video = Video.builder()
                .userId(userId)
                .studioJobId(studioJobId)
                .fileUrl(fileUrl)
                .partnersLink(partnersLink)
                .platformType(platformType)
                .title(title)
                .description(description)
                .sequence(sequence)
                .build();

        videoRepository.save(video);
        log.info("✅ 영상 저장 완료 - User: {}, Seq: {}", userId, sequence);
    }

    /**
     * 영상이 소셜 미디어에 업로드되었음을 기록합니다.
     */
    @Transactional
    public void addPostRecord(UUID videoId, SocialChannel channel, String postUrl) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        // 중복 업로드 기록 체크
        if (videoPostRepository.existsByVideoAndChannel(video, channel)) {
            log.warn("⚠️ 이미 업로드된 기록: Channel={}, VideoID={}", channel, videoId);
            return;
        }

        VideoPost post = VideoPost.builder()
                .video(video)
                .channel(channel)
                .postUrl(postUrl)
                .build();

        videoPostRepository.save(post);
        log.info("✅ 플랫폼 업로드 기록 저장 - Channel: {}, URL: {}", channel, postUrl);
    }

    /**
     * 영상 상세 정보를 조회하고 소유권을 검증합니다.
     */
    @Transactional(readOnly = true)
    public VideoResponse getVideo(UUID userId, UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        // [보안] 소유권 검증
        if (!video.getUserId().equals(userId)) {
            log.warn("🚨 타인 영상 조회 시도 - User: {}, VideoID: {}", userId, videoId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        return VideoResponse.from(video);
    }

    /**
     * 특정 유저가 생성한 모든 영상을 최신순으로 조회합니다.
     */
    @Transactional(readOnly = true)
    public List<VideoResponse> getMyVideos(UUID userId) {
        return videoRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(VideoResponse::from)
                .collect(Collectors.toList());
    }

    /**
     * 영상을 삭제하고 소유권을 검증합니다.
     */
    @Transactional
    public void deleteVideo(UUID userId, UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        if (!video.getUserId().equals(userId)) {
            log.warn("🚨 타인 영상 삭제 시도 - User: {}, VideoID: {}", userId, videoId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        videoRepository.delete(video);
        log.info("🗑️ 영상 삭제 완료 - User: {}, VideoID: {}", userId, videoId);
    }
}