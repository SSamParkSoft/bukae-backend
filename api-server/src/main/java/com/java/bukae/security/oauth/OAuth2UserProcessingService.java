package com.java.bukae.security.oauth;

import com.java.bukae.security.oauth.dto.OAuthAttributes;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountIdentityHasher;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

/**
 * OAuth2 로그인 과정 중 DB 트랜잭션이 필요한 로직을 전담하는 서비스.
 * <p>
 * <b>분리 목적:</b>
 * <ol>
 * <li>Spring AOP 의 Self-Invocation(자기 호출) 문제 해결 (같은 클래스 내 메서드 호출
 * 시 @Transactional 미적용)</li>
 * <li>Network I/O(소셜 통신)와 DB I/O(트랜잭션)의 명확한 책임 분리</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OAuth2UserProcessingService {

    private final UserRepository userRepository;
    private final AccountIdentityTombstoneRepository tombstoneRepository;
    private final AccountIdentityHasher identityHasher;
    private final AccountLifecycleFence lifecycleFence;

    /**
     * 사용자 정보 저장 및 갱신 (트랜잭션 보장).
     * <p>
     * 외부(CustomOAuth2UserService)에서 호출되므로 AOP Proxy가 정상 동작하여
     * 트랜잭션이 시작된 상태로 DB 작업을 수행합니다.
     *
     * @param attributes 소셜 로그인으로 가져온 정규화된 사용자 정보
     * @return DB에 저장/갱신된 User 엔티티
     */
    @Transactional
    public User processUser(OAuthAttributes attributes) {
        String provider = attributes.provider().trim().toLowerCase(Locale.ROOT);
        String providerId = attributes.providerId();

        UUID sameIdentityId = userRepository.findIdByProviderAndProviderId(provider, providerId)
                .orElse(null);
        User lockedIdentity = lockAndRecheckIdentity(sameIdentityId, provider, providerId);
        if (lockedIdentity != null) {
            return validateAndUpdateUser(lockedIdentity, attributes);
        }

        UUID sameEmailId = userRepository.findIdByEmail(attributes.email()).orElse(null);
        User lockedEmail = lockUser(sameEmailId);
        if (lockedEmail != null) {
            if (lockedEmail.getStatus() == UserStatus.WITHDRAWN) {
                lockedEmail = null;
            }
        }
        if (lockedEmail != null) {
            boolean sameProviderIdentity = provider.equals(lockedEmail.getProvider())
                    && providerId.equals(lockedEmail.getProviderId());
            if (sameProviderIdentity) {
                return validateAndUpdateUser(lockedEmail, attributes);
            }
            throw providerMismatch(lockedEmail, attributes);
        }

        String providerSubjectHash = identityHasher.hash(provider, providerId);
        boolean tombstoned = tombstoneRepository
                .findByProviderAndProviderSubjectHash(provider, providerSubjectHash)
                .isPresent();
        return createUser(attributes, tombstoned);
    }

    private User lockAndRecheckIdentity(UUID userId, String provider, String providerId) {
        User locked = lockUser(userId);
        if (locked == null || locked.getStatus() == UserStatus.WITHDRAWN) {
            return null;
        }
        if (!provider.equals(locked.getProvider()) || !providerId.equals(locked.getProviderId())) {
            return null;
        }
        return locked;
    }

    private User lockUser(UUID userId) {
        if (userId == null) {
            return null;
        }
        lifecycleFence.lock(userId);
        User locked = userRepository.findByIdForUpdate(userId).orElse(null);
        if (locked != null) {
            Hibernate.initialize(locked.getRoles());
        }
        return locked;
    }

    /**
     * 기존 회원 로그인 시 보안 검증 및 프로필 업데이트.
     */
    private User validateAndUpdateUser(User user, OAuthAttributes attributes) {
        // [보안] Provider 불일치 방지 (Account Takeover 방지)
        if (!canonicalProvider(user.getProvider()).equals(canonicalProvider(attributes.provider()))) {
            log.warn("[보안경고] 소셜 공급자 불일치 - Email: {}, Original: {}, Try: {}",
                    user.getEmail(), user.getProvider(), attributes.provider());
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("invalid_provider"),
                    "이미 " + user.getProvider() + " 계정으로 가입되어 있는 이메일입니다.");
        }

        // [보안] 계정 상태 검증 (정지된 유저)
        if (user.getStatus() == UserStatus.BANNED) {
            log.warn("[로그인차단] 정지된 사용자 접근 시도: {}", user.getEmail());
            throw new OAuth2AuthenticationException(new OAuth2Error("banned_user"), "운영 정책 위반으로 정지된 계정입니다.");
        }

        // [보안] 계정 상태 검증 (탈퇴한 유저)
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            log.warn("[로그인차단] 탈퇴한 사용자 접근 시도: {}", user.getEmail());
            throw new OAuth2AuthenticationException(new OAuth2Error("withdrawn_user"), "이미 탈퇴한 계정입니다.");
        }

        // 정보 갱신 (Dirty Checking 감지)
        log.info("[OAuth2] 기존 회원 로그인 성공: {}", user.getEmail());
        user.updateProfile(attributes.name(), attributes.picture());
        user.updateLastLogin();

        return user;
    }

    /**
     * 신규 회원 가입 처리.
     */
    private OAuth2AuthenticationException providerMismatch(User user, OAuthAttributes attributes) {
        log.warn("[보안경고] Provider identity 불일치 - Email: {}, Original: {}, Try: {}",
                user.getEmail(), user.getProvider(), attributes.provider());
        return new OAuth2AuthenticationException(
                new OAuth2Error("invalid_provider"),
                "이미 " + user.getProvider() + " 계정으로 가입되어 있는 이메일입니다.");
    }

    private String canonicalProvider(String provider) {
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("provider must not be blank");
        }
        return provider.trim().toLowerCase(Locale.ROOT);
    }

    private User createUser(OAuthAttributes attributes, boolean tombstoned) {
        log.info("[OAuth2] 신규 회원 가입 진행: {}", attributes.email());

        User user = attributes.toEntity();
        if (tombstoned) {
            user.markBetaInitialGrantIneligible();
        }

        // 초기 권한 설정
        user.addRole(Role.USER);
        user.updateLastLogin();

        return userRepository.save(user);
    }
}
