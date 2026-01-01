package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * [사용자 도메인 서비스]
 * <p>
 * 사용자(User) 엔티티의 생명주기(조회, 생성, 수정, 삭제)를 관리하는 핵심 비즈니스 로직입니다.
 * </p>
 * <p>
 * <b>기술적 특징:</b>
 * <ul>
 * <li><b>Read-Only Default:</b> 성능 최적화(Dirty Checking 비용 절감)를 위해 기본적으로 읽기 전용
 * 트랜잭션을 사용합니다.</li>
 * <li><b>Fail-Fast:</b> 조회 실패 시 {@code null}을 반환하지 않고, 즉시
 * 예외({@link BusinessException})를 던져 로직의 모호함을 없앱니다.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true) // 기본적으로 읽기 전용 (성능 최적화)
public class UserService {

    private final UserRepository userRepository;

    /**
     * <h3>[이메일 기반 사용자 조회]</h3>
     * 로그인 또는 중복 검사 시 사용되며, 이메일(Unique Key)을 기준으로 사용자를 식별합니다.
     *
     * @param email 조회할 사용자의 이메일 주소 (Nullable이 아니어야 함)
     * @return 조회된 {@link User} 엔티티 (유효한 경우)
     * @throws BusinessException 해당 이메일을 가진 회원이 존재하지 않을 경우 ({@code USER_NOT_FOUND})
     */
    public User getByEmail(String email) {
        return userRepository.findWithRolesByEmail(email)
                .orElseThrow(() -> {
                    // 로그 레벨은 DEBUG나 INFO 권장 (WARN/ERROR는 시스템 장애가 아니므로 지양)
                    log.debug("🔍 [User Lookup Fail] 존재하지 않는 이메일 조회 시도. (Email: {})", email);
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });
    }

    /**
     * <h3>[PK 기반 사용자 조회]</h3>
     * 내부 로직 처리를 위해 고유 식별자(UUID)로 사용자를 조회합니다.
     *
     * @param id 조회할 사용자의 UUID (Primary Key)
     * @return 조회된 {@link User} 엔티티
     * @throws BusinessException 해당 ID의 회원이 물리적으로 존재하지 않을 경우
     *                           ({@code USER_NOT_FOUND})
     */
    public User getById(UUID id) {
        return userRepository.findWithRolesById(id)
                .orElseThrow(() -> {
                    log.error("🚨 [Data Integrity] 존재하지 않는 UserID로 조회 요청 발생. (ID: {})", id);
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });
    }

    /**
     * <h3>[사용자 정보 저장 및 갱신 (Upsert)]</h3>
     * 사용자 엔티티를 영속화(Persist)하거나, 변경 사항을 감지하여 갱신(Merge)합니다.
     *
     * <ul>
     * <li><b>Insert:</b> ID가 없는 신규 객체일 경우 새로운 레코드를 생성합니다.</li>
     * <li><b>Update:</b> 이미 ID가 존재하는 객체일 경우 변경된 필드를 DB에 반영합니다.</li>
     * </ul>
     *
     * @param user 저장 또는 갱신할 {@link User} 도메인 객체
     * @return DB에 반영된 후의 최신 {@link User} 객체
     */
    @Transactional // 쓰기 작업이므로 트랜잭션 필수 (readOnly = false)
    public User saveOrUpdate(User user) {
        // 신규 가입인지 기존 수정인지 구분하여 로그를 남기면 운영에 도움이 됨
        boolean isNew = (user.getId() == null);

        User savedUser = userRepository.save(user);

        if (isNew) {
            log.info("🎉 [User Created] 신규 회원이 등록되었습니다. (ID: {}, Email: {})", savedUser.getId(), savedUser.getEmail());
        } else {
            log.info("📝 [User Updated] 회원 정보가 갱신되었습니다. (ID: {})", savedUser.getId());
        }

        return savedUser;
    }
}