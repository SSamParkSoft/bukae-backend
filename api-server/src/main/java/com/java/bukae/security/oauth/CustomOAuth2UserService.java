package com.java.bukae.security.oauth;

import com.java.bukae.security.oauth.dto.OAuthAttributes;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.entity.Role;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.entity.UserStatus;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final UserRepository userRepository;

    @Override
    @Transactional
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        // 1. 소셜 서비스(Google 등)에서 사용자 정보 가져오기
        OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate = new DefaultOAuth2UserService();
        OAuth2User oAuth2User = delegate.loadUser(userRequest);

        // 2. 어떤 소셜 서비스인지 구분 (google, naver 등)
        String registrationId = userRequest.getClientRegistration().getRegistrationId();
        String userNameAttributeName = userRequest.getClientRegistration()
                .getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName();

        // 3. DTO 변환 (소셜 서비스별 응답값 표준화)
        OAuthAttributes attributes = OAuthAttributes.of(registrationId, userNameAttributeName, oAuth2User.getAttributes());

        log.info("[OAuth2] 로그인 시도 - Provider: {}, Email: {}", registrationId, attributes.email());

        // 4. 사용자 저장 또는 정보 업데이트 (핵심 로직)
        User user = saveOrUpdate(attributes);

        // 5. [보안] 정지된(BANNED) 유저인지 확인
        if (user.getStatus() == UserStatus.BANNED) {
            log.warn("🚨 정지된 사용자 로그인 시도 차단: {}", user.getEmail());
            throw new OAuth2AuthenticationException(new OAuth2Error("banned_user"), "운영 정책 위반으로 정지된 계정입니다.");
        }

        // 6. [보안] 탈퇴한(WITHDRAWN) 유저 처리 (정책에 따라 복구하거나 막음)
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            log.warn("🚨 탈퇴한 사용자 로그인 시도: {}", user.getEmail());
            throw new OAuth2AuthenticationException(new OAuth2Error("withdrawn_user"), "탈퇴한 계정입니다.");
        }

        // 7. 통합 인증 객체(UserPrincipal) 반환
        return UserPrincipal.create(user, attributes.attributes());
    }

    /**
     * 사용자 정보 동기화 및 로그인 시간 갱신
     */
    private User saveOrUpdate(OAuthAttributes attributes) {
        User user = userRepository.findByEmail(attributes.email())
                .map(entity -> {
                    // [기존 회원] 이름/프로필 사진 업데이트 (변경된 User 엔티티 메서드 사용)
                    log.info("[User] 기존 회원 재방문: {}", attributes.email());
                    return entity.updateProfile(attributes.name(), attributes.picture());
                })
                .orElseGet(() -> {
                    // [신규 회원] 엔티티 생성
                    log.info("[User] 신규 회원 가입: {}", attributes.email());
                    return attributes.toEntity();
                });

        // 권한이 없으면 기본 권한 부여 (신규 가입 시)
        if (user.getRoles().isEmpty()) {
            user.addRole(Role.USER);
        }

        // [중요] 마지막 로그인 시간 갱신
        user.updateLastLogin();

        return userRepository.save(user);
    }
}