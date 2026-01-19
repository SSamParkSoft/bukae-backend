package com.java.bukae.product.service;

import com.java.bukae.external.coupang.CoupangClient;
import com.java.bukae.external.coupang.dto.CoupangDeeplinkResponse;
import com.java.bukae.product.dto.coupang.DeeplinkDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class CoupangDeeplinkService {

    private final CoupangClient coupangClient;

    /**
     * 쿠팡 상품 링크를 파트너스 트래킹 링크로 변환합니다.
     *
     * @param request 변환 요청 정보 (URL 목록, SubId)
     * @return 변환된 딥링크 정보 목록
     */
    public List<DeeplinkDto.Response> generateDeeplinks(DeeplinkDto.Request request) {
        if (request.getCoupangUrls() == null || request.getCoupangUrls().isEmpty()) {
            return Collections.emptyList();
        }

        log.info("🔗 [DeepLink] 링크 변환 요청 - 개수: {}, SubId: {}", request.getCoupangUrls().size(), request.getSubId());

        // 쿠팡 API 호출
        CoupangDeeplinkResponse response = coupangClient.generateDeeplink(request.getCoupangUrls(),
                request.getSubId());

        // 응답 변환
        if (response.getData() == null) {
            return Collections.emptyList();
        }

        return response.getData().stream()
                .map(data -> DeeplinkDto.Response.builder()
                        .originalUrl(data.getOriginalUrl())
                        .shortenUrl(data.getShortenUrl())
                        .landingUrl(data.getLandingUrl())
                        .build())
                .collect(Collectors.toList());
    }
}
