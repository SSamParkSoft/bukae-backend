package com.java.bukae.video.service;

import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.SocialPlatform;
import com.java.bukae.video.entity.Video;
import com.java.bukae.video.entity.VideoCounter;
import com.java.bukae.video.entity.VideoPost;
import com.java.bukae.video.repository.VideoCounterRepository;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.repository.VideoRepository;
import com.java.bukae.exception.ResourceNotFoundException;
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
     * [영상 생성 저장]
     * - StudioJob 완료 후 호출됨
     * - 파일 URL, 파트너스 링크, 쇼핑몰 정보 등을 모두 저장
     * - 비관적 락을 통해 유저별 순번(Sequence) 채번
     */
    @Transactional
    public void saveVideoResult(UUID userId, UUID studioJobId,
                                String fileUrl, String title, String description,
                                String partnersLink, ShoppingMall shoppingMall) {

        // 1. [Lock] 유저의 카운터 조회 (없으면 초기화)
        VideoCounter counter = videoCounterRepository.findByUserIdWithLock(userId)
                .orElseGet(() -> videoCounterRepository.save(
                        VideoCounter.builder().userId(userId).count(0L).build()
                ));

        // 2. 카운트 증가
        counter.increase();
        Long sequence = counter.getCount();

        // 3. 엔티티 생성
        Video video = Video.builder()
                .userId(userId)
                .studioJobId(studioJobId)
                .fileUrl(fileUrl)           // [수정] url -> fileUrl
                .partnersLink(partnersLink) // [추가]
                .shoppingMall(shoppingMall) // [추가]
                .title(title)
                .description(description)
                .sequence(sequence)
                .build();

        // 4. 저장
        videoRepository.save(video);
        log.info("영상 저장 완료 - User: {}, Seq: {}, Mall: {}", userId, sequence, shoppingMall);
    }

    /**
     * [업로드 기록 저장]
     * - 유튜브/틱톡 등에 업로드 후 호출됨
     * - 중복 업로드 방지 로직 포함
     */
    @Transactional
    public void addPostRecord(UUID videoId, SocialPlatform platform, String postUrl) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("영상을 찾을 수 없습니다."));

        // [추가] 이미 해당 플랫폼에 업로드된 기록이 있는지 확인
        if (videoPostRepository.existsByVideoAndPlatform(video, platform)) {
            log.warn("이미 {}에 업로드된 영상입니다. (VideoID: {})", platform, videoId);
            // 필요 시 예외를 던지거나, 기존 URL을 업데이트하는 방식으로 변경 가능
            // throw new IllegalStateException("이미 업로드된 영상입니다.");
            return;
        }

        VideoPost post = VideoPost.builder()
                .video(video)
                .platform(platform)
                .postUrl(postUrl)
                .build();

        videoPostRepository.save(post);
        log.info("플랫폼 업로드 기록 저장 - Platform: {}, URL: {}", platform, postUrl);
    }

    /**
     * [단건 조회]
     * - 영상 상세 정보 조회
     */
    @Transactional(readOnly = true)
    public VideoResponse getVideoById(UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found with id: " + videoId));
        return VideoResponse.from(video);
    }

    /**
     * [목록 조회] 내 영상만 조회하기
     * - 기존 getAllVideos()는 모든 유저의 영상을 가져오므로 삭제했습니다.
     * - 대신 유저 ID를 기반으로 조회합니다.
     */
    @Transactional(readOnly = true)
    public List<VideoResponse> getMyVideos(UUID userId) {
        return videoRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream() // 최신순 정렬 권장
                .map(VideoResponse::from)
                .collect(Collectors.toList());
    }

    /**
     * [삭제] 영상 삭제
     * - 연관된 VideoPost(업로드 기록)도 Cascade 설정에 의해 같이 삭제됨
     */
    @Transactional
    public void deleteVideo(UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found with id: " + videoId));

        // 실제 파일(S3/Supabase) 삭제 로직도 여기에 추가하면 좋습니다.
        // storageService.deleteFile(video.getFileUrl());

        videoRepository.delete(video);
        log.info("영상 삭제 완료 - VideoID: {}", videoId);
    }
}