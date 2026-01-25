package com.java.bukae.user.service.mall;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.user.dto.mall.MallConfigRequest;
import com.java.bukae.user.entity.mall.UserMallConfig;
import com.java.bukae.user.repository.mall.UserMallConfigRepository;
import com.java.bukae.user.dto.mall.MallConfigResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * <h2>사용자 쇼핑몰 설정 도메인 서비스</h2>
 * <p>
 * 사용자의 제휴 쇼핑몰(Coupang, AliExpress 등)별 설정 정보를 관리하는 서비스입니다.<br>
 * 트래킹 ID와 같은 수익화 필수 데이터를 안전하게 저장하고 조회하는 책임을 가집니다.
 * </p>
 *
 * <h3>주요 책임</h3>
 * <ul>
 * <li><b>Data Consistency:</b> 설정 생성 및 수정 시 유저 검증 및 데이터 무결성 보장</li>
 * <li><b>Upsert Strategy:</b> 중복 생성을 방지하고 단일 설정값을 유지하는 로직 구현</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserMallConfigService {

    private final UserMallConfigRepository configRepository;
    private final UserRepository userRepository;

    /**
     * <h3>쇼핑몰 설정 저장 및 갱신 (Upsert)</h3>
     * <p>
     * 사용자의 특정 쇼핑몰 설정이 이미 존재하면 업데이트하고, 없으면 새로 생성합니다.<br>
     * 클라이언트로부터 전달받은 {@code MallType} 문자열의 유효성도 이 단계에서 검증합니다.
     * </p>
     *
     * @param userId  설정을 소유할 사용자의 PK
     * @param request 설정할 쇼핑몰 타입과 트래킹 ID가 포함된 요청 객체
     * @return 저장된 설정 정보를 담은 응답 DTO
     * @throws IllegalArgumentException 유효하지 않은 MallType이 전달된 경우
     * @throws BusinessException        사용자를 찾을 수 없는 경우
     */
    @Transactional
    public MallConfigResponse saveOrUpdateConfig(UUID userId, MallConfigRequest request) {
        // 1. [Validation] 쇼핑몰 타입 Enum 변환 및 검증 (Business Rule)
        MallType mallType = MallType.valueOf(request.mallType());

        // 2. [Upsert Logic] 조회 후 존재하면 Update, 없으면 Create
        UserMallConfig config = configRepository.findByUserIdAndMallType(userId, mallType)
                .map(existing -> {
                    // [Update] Dirty Checking 대상이지만, 명시적 변경 로그를 위해 세터 호출
                    existing.updateTrackingId(request.trackingId());
                    log.info("♻️ [MallConfig] 기존 설정 갱신 - User: {}, Mall: {}", userId, mallType);
                    return existing;
                })
                .orElseGet(() -> {
                    // [Create] 신규 생성 시 참조 무결성(Referential Integrity) 확인
                    User user = userRepository.findById(Objects.requireNonNull(userId))
                            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

                    log.info("✨ [MallConfig] 신규 설정 생성 - User: {}, Mall: {}", userId, mallType);
                    return UserMallConfig.builder()
                            .user(user)
                            .mallType(mallType)
                            .trackingId(request.trackingId())
                            .build();
                });

        // 3. [Persistence] 영속화 및 DTO 변환
        // save() 호출은 신규 엔티티의 경우 필수이며, 변경 감지(Dirty Checking) 패턴에서도 명시적 의미를 위해 사용 가능
        return MallConfigResponse.from(configRepository.save(Objects.requireNonNull(config)));
    }

    /**
     * <h3>사용자별 전체 쇼핑몰 설정 조회</h3>
     * <p>
     * 특정 사용자가 등록한 모든 쇼핑몰 설정 목록을 조회합니다.<br>
     * 주로 설정 페이지 초기 진입 시 데이터 로딩용으로 사용됩니다.
     * </p>
     *
     * @param userId 대상 사용자 PK
     * @return 설정 정보 DTO 리스트 (설정이 없으면 빈 리스트 반환)
     */
    public List<MallConfigResponse> getConfigsByUserId(UUID userId) {
        log.debug("🔍 [MallConfig Lookup] 유저 설정 목록 조회 요청 - UserID: {}", userId);

        return configRepository.findAllByUserId(userId).stream()
                .map(MallConfigResponse::from)
                .toList();
    }
}