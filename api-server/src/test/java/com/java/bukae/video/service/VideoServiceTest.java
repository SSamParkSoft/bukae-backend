package com.java.bukae.video.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.SocialChannel;
import com.java.bukae.video.entity.Video;
import com.java.bukae.video.entity.VideoCounter;
import com.java.bukae.video.repository.VideoCounterRepository;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.repository.VideoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VideoServiceTest {

    @Mock
    private VideoRepository videoRepository;
    @Mock
    private VideoCounterRepository videoCounterRepository;
    @Mock
    private VideoPostRepository videoPostRepository;

    @InjectMocks
    private VideoService videoService;

    // ========================================================================================
    // [CRITICAL] 보안 검증 (Security & IDOR)
    // 리소스 소유권 검증은 서비스의 신뢰도와 직결되는 가장 중요한 테스트입니다.
    // ========================================================================================

    @Test
    @DisplayName("영상 조회 시 소유자가 일치하면 정상적으로 데이터를 반환한다")
    void getVideo_shouldReturn_whenOwnerMatches() {
        // given
        UUID userId = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        Video video = Video.builder().userId(userId).title("My Video").build(); // Owner == requester

        given(videoRepository.findById(videoId)).willReturn(Optional.of(video));

        // when
        VideoResponse response = videoService.getVideo(userId, videoId);

        // then
        assertThat(response.title()).isEqualTo("My Video");
    }

    @Test
    @DisplayName("[보안] 타인의 영상을 조회를 시도하면 예외(ACCESS_DENIED)를 던져 방어한다")
    void getVideo_shouldThrow_whenOwnerMismatch() {
        // given
        UUID ownerId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID(); // 공격자
        UUID videoId = UUID.randomUUID();
        Video video = Video.builder().userId(ownerId).build();

        given(videoRepository.findById(videoId)).willReturn(Optional.of(video));

        // when & then
        assertThatThrownBy(() -> videoService.getVideo(attackerId, videoId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);
    }

    @Test
    @DisplayName("[보안] 타인의 영상을 삭제 시도 시 예외를 던지고, 절대 삭제 로직이 실행되지 않아야 한다")
    void deleteVideo_shouldBlock_whenOwnerMismatch() {
        // given
        UUID ownerId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        Video video = Video.builder().userId(ownerId).build();

        given(videoRepository.findById(videoId)).willReturn(Optional.of(video));

        // when & then
        assertThatThrownBy(() -> videoService.deleteVideo(attackerId, videoId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        // CRITICAL: 실제 delete 메서드가 호출되지 않았는지 검증 (중요)
        verify(videoRepository, never()).delete(any());
    }

    // ========================================================================================
    // [LOGIC] 비즈니스 로직 및 정합성 검증 (Business Logic & Integrity)
    // 데이터 중복 방지, 시퀀스 생성 등 핵심 로직을 검증합니다.
    // ========================================================================================

    @Test
    @DisplayName("외부 플랫폼 업로드 이력 저장 시 중복된 채널이면 저장을 건너뛴다 (멱등성 보장)")
    void addPostRecord_shouldSkip_whenAlreadyExists() {
        // given
        UUID videoId = UUID.randomUUID();
        Video video = Video.builder().build();
        SocialChannel channel = SocialChannel.YOUTUBE;

        given(videoRepository.findById(videoId)).willReturn(Optional.of(video));
        // 이미 업로드된 이력이 존재한다고 가정
        given(videoPostRepository.existsByVideoAndChannel(video, channel)).willReturn(true);

        // when
        videoService.addPostRecord(videoId, channel, "http://new-url.com");

        // then
        // 중복 시에는 save 동작이 일어나지 않아야 함
        assertThat(video.getPosts()).isEmpty(); // addPost()가 호출되지 않음
    }

    @Test
    @DisplayName("영상 시퀀스 발급: 기존 카운터가 존재하면 1 증가시킨 값을 반환한다")
    void reserveNextSequence_shouldIncrease() {
        // given
        UUID userId = UUID.randomUUID();
        // 기존 10번까지 발급된 상태
        VideoCounter counter = VideoCounter.builder().userId(userId).count(10L).build();

        // Service 내부 로직: find -> (없으면 save) -> findWithLock
        given(videoCounterRepository.findByUserId(userId)).willReturn(Optional.of(counter));
        given(videoCounterRepository.findByUserIdWithLock(userId)).willReturn(Optional.of(counter));

        // when
        Long seq = videoService.reserveNextSequence(userId);

        // then
        assertThat(seq).isEqualTo(11L); // 10 -> 11
        assertThat(counter.getCount()).isEqualTo(11L); // 객체 상태 변경 확인
    }

    @Test
    @DisplayName("영상 시퀀스 발급: 첫 요청(카운터 없음) 시 0부터 시작하여 1을 반환한다")
    void reserveNextSequence_shouldInit_whenFirstTime() {
        // given
        UUID userId = UUID.randomUUID();

        // 1. 처음 조회 시 없음
        given(videoCounterRepository.findByUserId(userId)).willReturn(Optional.empty());

        // 2. 없어서 새로 생성 저장 (Mocking save behavior)
        given(videoCounterRepository.save(any(VideoCounter.class))).willAnswer(inv -> inv.getArgument(0));

        // 3. 락 조회 시 (위에서 저장된) 새 객체 반환 가정
        VideoCounter newCounter = VideoCounter.builder().userId(userId).count(0L).build();
        given(videoCounterRepository.findByUserIdWithLock(userId)).willReturn(Optional.of(newCounter));

        // when
        Long seq = videoService.reserveNextSequence(userId);

        // then
        assertThat(seq).isEqualTo(1L); // 0 -> 1
    }

    @Test
    @DisplayName("영상 결과 저장: 모든 필드가 엔티티에 올바르게 매핑되어 저장된다")
    void saveVideoResult_shouldMapFieldsCorrectly() {
        // given
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String url = "http://cdn.com/video.mp4";

        // when
        videoService.saveVideoResult(
                userId, jobId, url, "Title", "Desc", "Link", PlatformType.COUPANG, 1L);

        // then
        verify(videoRepository).save(argThat(video -> video.getUserId().equals(userId) &&
                video.getStudioJobId().equals(jobId) &&
                video.getFileUrl().equals(url) &&
                video.getTitle().equals("Title") &&
                video.getSequence() == 1L));
    }
}
