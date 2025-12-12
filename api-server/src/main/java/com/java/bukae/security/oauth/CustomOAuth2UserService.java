package com.java.bukae.security.oauth;

import com.java.bukae.user.entity.Role;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    private final UserRepository userRepository;

    @Override
    @Transactional
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        // 1. 구글 API 호출하여 유저 정보 획득
        OAuth2User oAuth2User = super.loadUser(userRequest);
        Map<String, Object> attributes = oAuth2User.getAttributes();

        // 2. 데이터 추출 (구글 기준)
        String providerId = (String) attributes.get("sub"); // 구글 고유 ID
        String email = (String) attributes.get("email");
        String name = (String) attributes.get("name");

        log.info("구글 로그인 시도: email={}", email);

        // 3. 저장 또는 업데이트
        User user = saveOrUpdate(email, name, providerId);

        // 4. 시큐리티용 객체 반환
        return new CustomOAuth2User(user, attributes);
    }

    private User saveOrUpdate(String email, String name, String providerId) {
        return userRepository.findByEmail(email)
                .map(entity -> entity.updateName(name)) // 이미 존재하면 이름 업데이트
                .orElseGet(() -> {
                    // 존재하지 않으면 신규 생성
                    User newUser = User.builder()
                            .email(email)
                            .name(name)
                            .password(null) // 소셜은 PW 없음
                            .provider("google")
                            .providerId(providerId)
                            .build();

                    // 기본 권한 추가 (Set<Role>)
                    newUser.addRole(Role.USER);

                    return userRepository.save(newUser);
                });
    }
}