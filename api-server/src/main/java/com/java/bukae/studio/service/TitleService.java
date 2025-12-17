package com.java.bukae.studio.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.studio.dto.CreateTitleResponse;
import com.java.bukae.video.entity.VideoCounter;
import com.java.bukae.video.repository.VideoCounterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TitleService {

    private final GeminiClient geminiClient;
    private final VideoCounterRepository videoCounterRepository;

    @Transactional(readOnly = true)
    public CreateTitleResponse createVideoTitle(UUID userId, String productDescription, String script) {

        // 1. Gemini 호출하여 제목 생성
        String generatedTitle = geminiClient.generateVideoTitle(productDescription, script);

        // 2. 현재 유저의 영상 개수 조회 (없으면 0)
        Long currentCount = videoCounterRepository.findById(userId)
                .map(VideoCounter::getCount)
                .orElse(0L);

        // 3. 다음 영상 순번 계산 (현재 + 1)
        long nextSequence = currentCount + 1;

        // 4. 설명 문구 포맷팅
        String generatedDescription = String.format("자세한 정보는 프로필 링크 %d번을 참고해주세요", nextSequence);

        log.info("✨ AI 제목/설명 생성 완료 - User: {}, NextSeq: {}", userId, nextSequence);

        return new CreateTitleResponse(generatedTitle, generatedDescription);
    }
}