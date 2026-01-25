package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * <h2>[사용자 도메인 서비스]</h2>
 * <p>
 * 사용자(User) 엔티티의 조회, 생성, 수정 등 핵심 비즈니스 로직을 담당합니다.
 * </p>
 * <p>
 * <b>기술 적용:</b>
 * <ul>
 * <li><b>Transaction:</b> 성능 최적화를 위해 기본적으로 {@code readOnly = true}를 적용합니다.</li>
 * <li><b>Caching:</b> 반복 조회되는 사용자 정보는 Caffeine Cache를 통해 응답 속도를 개선합니다.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;

    /**
     * 이메일 기반 사용자 조회 (로그인/중복검사 등)
     *
     * @param email 조회할 사용자 이메일
     * @return 조회된 User 엔티티
     * @throws BusinessException 사용자가 존재하지 않을 경우 (USER_NOT_FOUND)
     */
    public User getByEmail(String email) {
        return userRepository.findWithRolesByEmail(email)
                .orElseThrow(() -> {
                    log.debug("🔍 [User Service] 이메일 조회 실패: {}", email);
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });
    }

    /**
     * PK 기반 사용자 조회 (캐시 적용)
     * <p>
     * <b>Cache Strategy:</b>
     * <ul>
     * <li>10분간 메모리에 캐싱되어 DB 조회를 최소화합니다.</li>
     * <li>Cache Miss 발생 시 DB에서 조회 후 자동으로 캐싱합니다.</li>
     * </ul>
     * </p>
     *
     * @param id 사용자 UUID
     * @return 조회된 User 엔티티
     */
    @Cacheable(value = "users", key = "#id")
    public User getById(UUID id) {
        return userRepository.findWithRolesById(id)
                .orElseThrow(() -> {
                    log.error("🚨 [User Service] 존재하지 않는 ID 조회 요청: {}", id);
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });
    }

    /**
     * 사용자 정보 저장 및 갱신 (Cache Eviction)
     * <p>
     * 정보 변경 시 데이터 정합성을 위해 해당 사용자의 캐시를 제거합니다.
     * </p>
     *
     * @param user 저장/갱신할 User 객체
     * @return 저장된 최신 User 객체
     */
    @Transactional
    @CacheEvict(value = "users", key = "#user.id", condition = "#user.id != null")
    public User saveOrUpdate(User user) {
        boolean isNew = (user.getId() == null);
        User savedUser = userRepository.save(user);

        if (isNew) {
            log.info("🎉 [User Service] 신규 회원 가입 (ID: {}, Email: {})", savedUser.getId(), savedUser.getEmail());
        } else {
            log.info("📝 [User Service] 회원 정보 수정 (ID: {})", savedUser.getId());
        }

        return savedUser;
    }
}