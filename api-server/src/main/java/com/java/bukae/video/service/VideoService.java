package com.java.bukae.video.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.*;
import com.java.bukae.video.repository.VideoCounterRepository;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.repository.VideoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * [Video Domain Service]
 * <p>
 * 영상 자원(Asset)의 생명주기 및 메타데이터를 관리하는 핵심 비즈니스 로직입니다.
 * </p>
 * <p>
 * <b>주요 책임:</b>
 * <ul>
 * <li>영상 메타데이터 저장 및 조회 (CRUD)</li>
 * <li>영상 소유권 검증 (Resource Ownership Check)</li>
 * <li>외부 플랫폼(Youtube, Instagram 등) 업로드 이력 관리</li>
 * <li>영상 시퀀스(번호표) 발급 및 동시성 제어</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true) // [Performance] 기본적으로 조회 모드로 동작 (Dirty Checking 비용 절감)
public class VideoService {

    private final VideoRepository videoRepository;
    private final VideoCounterRepository videoCounterRepository;
    private final VideoPostRepository videoPostRepository;

    /**
     * <b>[비동기 작업 결과 저장]</b><br>
     * 스튜디오(Studio)에서 생성이 완료된 영상의 최종 결과를 DB에 적재합니다.
     * <p>
     * Note: 파라미터가 많아지는 경우 'SaveVideoCommand' 객체로 리팩토링을 고려할 수 있습니다.
     * </p>
     *
     * @param userId       요청자(소유자) ID
     * @param studioJobId  비동기 작업 식별자 (Trace ID)
     * @param fileUrl      CDN 에 업로드된 최종 영상 URL
     * @param title        영상 제목
     * @param description  영상 설명
     * @param partnersLink 파트너스 링크
     * @param platformType 타겟 플랫폼 타입
     * @param sequence     사전에 발급받은 시퀀스 번호 (nullable check 필요)
     */
    @Transactional // Write 모드
    public void saveVideoResult(UUID userId, UUID studioJobId,
            String fileUrl, String title, String description,
            String partnersLink, PlatformType platformType,
            Long sequence) {

        // 빌더 패턴을 사용하여 엔티티 생성
        Video video = Video.builder()
                .userId(userId)
                .studioJobId(studioJobId)
                .fileUrl(fileUrl)
                .title(title)
                .description(description)
                .partnersLink(partnersLink)
                .platformType(platformType)
                .sequence(sequence != null ? sequence : 0L) // Null Safety
                .build();

        videoRepository.save(Objects.requireNonNull(video));

        log.info("✅ 영상 데이터 저장 완료 - User: {}, JobID: {}, Seq: {}", userId, studioJobId, sequence);
    }

    /**
     * <b>[업로드 이력 기록]</b><br>
     * 영상이 외부 소셜 미디어에 업로드되었음을 기록합니다.
     */
    @Transactional
    public void addPostRecord(UUID videoId, SocialChannel channel, String postUrl) {
        Video video = videoRepository.findById(Objects.requireNonNull(videoId))
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        if (videoPostRepository.existsByVideoAndChannel(video, channel)) {
            log.info("⚠️ 이미 업로드된 이력이 존재합니다 (Skip) - Channel: {}, VideoID: {}", channel, videoId);
            return;
        }

        VideoPost post = VideoPost.builder()
                .channel(channel)
                .postUrl(postUrl)
                .build();

        video.addPost(post);

        log.info("✅ 플랫폼 업로드 이력 저장 - Channel: {}, URL: {}", channel, postUrl);
    }

    /**
     * <b>[영상 상세 조회]</b><br>
     * 소유권 검증을 포함하여 영상 정보를 반환합니다.
     *
     * @return VideoResponse (Record or DTO)
     * @throws BusinessException 소유권이 없거나 영상이 존재하지 않을 때
     */
    public VideoResponse getVideo(UUID userId, UUID videoId) {
        Video video = videoRepository.findById(Objects.requireNonNull(videoId))
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        validateOwnership(video, userId); // 소유권 검증 로직 분리 (Clean Code)

        return VideoResponse.from(video);
    }

    /**
     * <b>[내 영상 목록 조회]</b><br>
     * 유저의 모든 영상을 최신순으로 조회합니다.
     */
    public List<VideoResponse> getMyVideos(UUID userId) {
        return videoRepository.findAllByUserIdOrderByCreatedAtDesc(Objects.requireNonNull(userId)).stream()
                .map(VideoResponse::from) // Java 17+ Record의 static method 활용
                .collect(Collectors.toList());
    }

    /**
     * <b>[영상 삭제]</b><br>
     * 소유권 확인 후 영상을 영구 삭제합니다 (Hard Delete).
     */
    @Transactional
    public void deleteVideo(UUID userId, UUID videoId) {
        Video video = videoRepository.findById(Objects.requireNonNull(videoId))
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        validateOwnership(video, userId);

        videoRepository.delete(Objects.requireNonNull(video));
        log.info("🗑️ 영상 삭제 완료 - User: {}, VideoID: {}", userId, videoId);
    }

    /**
     * <b>[시퀀스 발급 (동시성 제어)]</b><br>
     * "비관적 락(Pessimistic Lock)"을 사용하여 중복되지 않는 순차 번호를 발급합니다.
     *
     * @return 1부터 시작하는 증가된 시퀀스 값
     */
    @Transactional
    public Long reserveNextSequence(UUID userId) {
        Objects.requireNonNull(userId);
        /*
         * 1. [Create-If-Not-Exists]
         * 락을 걸기 전에 데이터가 있는지 확인하고, 없으면 생성합니다.
         */
        if (videoCounterRepository.findByUserId(userId).isEmpty()) {
            videoCounterRepository.save(
                    Objects.requireNonNull(VideoCounter.builder().userId(userId).count(0L).build()));
        }

        /*
         * 2. [Lock & Update]
         * PESSIMISTIC_WRITE 락으로 레코드를 잡고 카운트를 증가시킵니다.
         * 다른 트랜잭션은 이 블록이 끝날 때까지 대기합니다.
         */
        VideoCounter lockedCounter = videoCounterRepository.findByUserIdWithLock(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));

        lockedCounter.increase();

        log.info("🎫 영상 번호표 발급 - User: {}, AssignedSeq: {}", userId, lockedCounter.getCount());
        return lockedCounter.getCount();
    }

    // --- Private Helper Methods ---

    /**
     * 영상 소유권 검증 (Private Helper)
     * 중복되는 검증 로직을 추출하여 재사용성을 높입니다.
     */
    private void validateOwnership(Video video, UUID userId) {
        if (!video.getUserId().equals(userId)) {
            log.warn("🚨 권한 없는 접근 감지 - Requester: {}, Owner: {}, Video: {}", userId, video.getUserId(), video.getId());
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }
}