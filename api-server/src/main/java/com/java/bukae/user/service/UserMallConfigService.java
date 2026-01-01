package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.user.dto.MallConfigRequest;
import com.java.bukae.user.entity.UserMallConfig;
import com.java.bukae.user.repository.UserMallConfigRepository;
import com.java.bukae.user.dto.MallConfigResponse;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * [사용자 쇼핑몰 설정 서비스]
 * <p>
 * 유저별 트래킹 ID 관리 및 검색 로직을 위한 설정 데이터 조립을 담당합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserMallConfigService {

    private final UserMallConfigRepository configRepository;
    private final UserRepository userRepository;

    /**
     * <h3>[설정 저장 및 갱신 (Upsert)]</h3>
     * 실무 표준인 'Find -> Map or Create' 전략을 사용합니다.
     */
    @Transactional
    public MallConfigResponse saveOrUpdateConfig(UUID userId, MallConfigRequest request) {
        // 1. 컨트롤러가 하던 Enum 변환을 서비스가 수행 (비즈니스 규칙에 속함)
        MallType mallType = MallType.valueOf(request.mallType());

        // 2. 기존 로직 수행 (Find -> Update or Create)
        UserMallConfig config = configRepository.findByUserIdAndMallType(userId, mallType)
                .map(existing -> {
                    existing.updateTrackingId(request.trackingId());
                    return existing;
                })
                .orElseGet(() -> {
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

                    return UserMallConfig.builder()
                            .user(user)
                            .mallType(mallType)
                            .trackingId(request.trackingId())
                            .build();
                });

        return MallConfigResponse.from(configRepository.save(config));
    }

    /**
     * <h3>[유저별 전체 설정 조회]</h3>
     * <p>
     * 조회된 엔티티 리스트를 Stream API를 통해 DTO 리스트로 변환하여 반환합니다.
     * </p>
     */
    public List<MallConfigResponse> getConfigsByUserId(UUID userId) {
        log.debug("🔍 [MallConfig Lookup] 유저 설정 목록 조회 - userId: {}", userId);

        return configRepository.findAllByUserId(userId).stream()
                .map(MallConfigResponse::from) // ✨ 메서드 참조로 깔끔하게 해결
                .toList();
    }
}