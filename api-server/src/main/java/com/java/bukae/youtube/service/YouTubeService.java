package com.java.bukae.youtube.service;

import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.auth.oauth2.TokenResponse;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.InputStreamContent;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.youtube.YouTube;
import com.google.api.services.youtube.model.*;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.SocialChannel;
import com.java.bukae.video.entity.VideoPost;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.service.VideoService;
import com.java.bukae.youtube.dto.YouTubeStatsResponse;
import com.java.bukae.youtube.entity.YouTubeCredential;
import com.java.bukae.youtube.repository.YouTubeCredentialRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class YouTubeService {

    private final YouTubeCredentialRepository credentialRepository;
    private final VideoService videoService;
    private final VideoPostRepository videoPostRepository;

    @Value("${google.client.id}")
    private String clientId;

    @Value("${google.client.secret}")
    private String clientSecret;

    @Value("${google.redirect.uri}")
    private String redirectUri;

    private static final JsonFactory JSON_FACTORY = GsonFactory.getDefaultInstance();
    private static final List<String> SCOPES = List.of(
            "https://www.googleapis.com/auth/youtube.upload",
            "https://www.googleapis.com/auth/youtube.readonly"
    );

    // 유튜브 비디오 ID 추출용 정규식 패턴
    private static final Pattern YOUTUBE_ID_PATTERN = Pattern.compile(
            "(v=|shorts/|youtu.be/|embed/)([a-zA-Z0-9_-]{11})"
    );

    public String getAuthorizationUrl() throws GeneralSecurityException, IOException {
        return getFlow().newAuthorizationUrl()
                .setRedirectUri(redirectUri)
                .setAccessType("offline")
                .setApprovalPrompt("force")
                .build();
    }

    @Transactional
    public void exchangeAndSaveToken(String code, UUID userId) throws GeneralSecurityException, IOException {
        TokenResponse response = getFlow().newTokenRequest(code).setRedirectUri(redirectUri).execute();

        if (response.getRefreshToken() != null) {
            YouTubeCredential credential = credentialRepository.findByUserId(userId)
                    .orElse(YouTubeCredential.builder().userId(userId).build());
            credential.updateRefreshToken(response.getRefreshToken());
            credentialRepository.save(credential);
            log.info("✅ 유튜브 토큰 저장 완료: {}", userId);
        } else {
            log.warn("⚠️ Refresh Token 없음.");
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
    }

    @Transactional
    public String uploadVideoToYouTube(UUID userId, UUID videoId) throws Exception {
        // 소유권 검증된 영상 정보 획득
        VideoResponse videoInfo = videoService.getVideo(userId, videoId);
        YouTube youtube = buildYouTubeClient(userId);

        Video video = new Video();
        VideoSnippet snippet = new VideoSnippet();
        snippet.setTitle(videoInfo.title());

        StringBuilder descBuilder = new StringBuilder();
        if (videoInfo.description() != null) {
            descBuilder.append(videoInfo.description());
        }
        if (videoInfo.partnersLink() != null && !videoInfo.partnersLink().isBlank()) {
            descBuilder.append("\n\n🔗 구매 링크: ").append(videoInfo.partnersLink());
        }
        snippet.setDescription(descBuilder.toString());

        snippet.setTags(List.of("Shorts", "AI", "Review"));
        video.setSnippet(snippet);

        VideoStatus status = new VideoStatus();
        status.setPrivacyStatus("private"); // 기본 비공개 업로드
        video.setStatus(status);

        // 영상 파일 스트림 로드
        InputStreamContent mediaContent = new InputStreamContent(
                "video/mp4",
                new URL(videoInfo.fileUrl()).openStream()
        );

        // 유튜브 API를 통한 업로드 요청
        YouTube.Videos.Insert request = youtube.videos()
                .insert(Collections.singletonList("snippet,status"), video, mediaContent);
        Video response = request.execute();

        String youtubeVideoId = response.getId();
        String youtubeUrl = "https://www.youtube.com/shorts/" + youtubeVideoId;

        // 업로드 기록 저장
        videoService.addPostRecord(videoId, SocialChannel.YOUTUBE, youtubeUrl);

        log.info("✅ 유튜브 업로드 성공! VideoID: {}", youtubeVideoId);
        return youtubeUrl;
    }

    @Transactional(readOnly = true)
    public YouTubeStatsResponse getVideoStats(UUID userId, UUID videoId) throws Exception {
        // 소유권 검증 (내 영상인지 확인)
        videoService.getVideo(userId, videoId);

        // 유튜브 업로드 기록 조회
        VideoPost post = videoPostRepository.findByVideoIdAndChannel(videoId, SocialChannel.YOUTUBE)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        String youtubeVideoId = extractVideoIdFromUrl(post.getPostUrl());

        YouTube youtube = buildYouTubeClient(userId);

        // 유튜브 API를 통한 통계 조회
        VideoListResponse response = youtube.videos().list(Collections.singletonList("statistics"))
                .setId(Collections.singletonList(youtubeVideoId))
                .execute();

        if (response.getItems().isEmpty()) {
            throw new BusinessException(ErrorCode.VIDEO_NOT_FOUND);
        }

        VideoStatistics stats = response.getItems().get(0).getStatistics();

        return new YouTubeStatsResponse(
                stats.getViewCount(),
                stats.getLikeCount(),
                stats.getCommentCount()
        );
    }

    // ================= [Helpers] =================

    private YouTube buildYouTubeClient(UUID userId) throws GeneralSecurityException, IOException {
        YouTubeCredential userCred = credentialRepository.findByUserId(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_REQUIRED));

        // Refresh Token 으로 Credential 객체 생성 (자동 Access Token 갱신 기능 포함)
        Credential credential = getFlow().createAndStoreCredential(
                new TokenResponse().setRefreshToken(userCred.getRefreshToken()),
                userId.toString()
        );

        return new YouTube.Builder(GoogleNetHttpTransport.newTrustedTransport(), JSON_FACTORY, credential)
                .setApplicationName("Bukae-Service")
                .build();
    }

    private GoogleAuthorizationCodeFlow getFlow() throws GeneralSecurityException, IOException {
        NetHttpTransport httpTransport = GoogleNetHttpTransport.newTrustedTransport();
        GoogleClientSecrets.Details details = new GoogleClientSecrets.Details();
        details.setClientId(clientId);
        details.setClientSecret(clientSecret);

        return new GoogleAuthorizationCodeFlow.Builder(
                httpTransport, JSON_FACTORY,
                new GoogleClientSecrets().setInstalled(details), SCOPES)
                .setAccessType("offline")
                .build();
    }

    /**
     * URL 에서 11자리 유튜브 비디오 ID 추출
     */
    private String extractVideoIdFromUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }

        Matcher matcher = YOUTUBE_ID_PATTERN.matcher(url);
        if (matcher.find()) {
            return matcher.group(2); // ID 부분 반환
        }

        log.error("❌ 유튜브 Video ID 추출 실패: {}", url);
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
}