package com.java.bukae.security.oauth;

import com.java.bukae.security.oauth.dto.OAuthAttributes;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.entity.account.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 소셜 로그인(OAuth2) 요청의 진입점(Entry Point).
 * <p>
 * <b>주요 역할:</b>
 * <ol>
 * <li>외부 소셜 플랫폼(Google, Naver, Kakao)으로부터 유저 정보를 로드 (Network I/O)</li>
 * <li>플랫폼별 응답 데이터를 표준 DTO(OAuthAttributes)로 정규화</li>
 * <li>DB 트랜잭션이 필요한 처리는 별도 서비스({@link OAuth2UserProcessingService})로 위임</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final OAuth2UserProcessingService oAuth2UserProcessingService;

    /**
     * OAuth2UserRequest를 받아 사용자 정보를 로드하고 인증 객체를 반환합니다.
     * <p>
     * <b>[트랜잭션 분리 설계 적용]</b><br>
     * 이 메서드는 트랜잭션 없이 실행되어 외부 API 호출(Network I/O) 시간을 DB 커넥션 점유 시간에서 제외합니다.
     * 실제 DB 저장/수정 로직은 {@code oAuth2UserProcessingService.processUser()}를 호출하여
     * 별도의 트랜잭션 내에서 안전하게 처리합니다.
     */
    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {

        // 1. 소셜 서비스(Google 등)의 사용자 정보 조회 (Network I/O 발생 - 트랜잭션 없음)
        OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate = new DefaultOAuth2UserService();
        OAuth2User oAuth2User = delegate.loadUser(userRequest);

        // 2. 플랫폼 정보 추출
        String registrationId = userRequest.getClientRegistration().getRegistrationId();
        String userNameAttributeName = userRequest.getClientRegistration()
                .getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName();
        Map<String, Object> originalAttributes = oAuth2User.getAttributes();

        // 3. 내부 시스템 표준 DTO 변환
        OAuthAttributes attributes = OAuthAttributes.of(registrationId, userNameAttributeName, originalAttributes);

        log.info("[OAuth2] 로그인 요청 감지 - Provider: {}, Email: {}", registrationId, attributes.email());

        // 4. 회원 가입 및 정보 갱신 처리 위임 (여기서 트랜잭션 시작)
        // 별도 Bean의 메서드를 호출하므로 AOP Proxy가 정상 작동함
        User user = oAuth2UserProcessingService.processUser(attributes);

        // 5. 통합 인증 객체(UserPrincipal) 생성 및 반환
        return UserPrincipal.create(user, attributes.attributes());
    }
}