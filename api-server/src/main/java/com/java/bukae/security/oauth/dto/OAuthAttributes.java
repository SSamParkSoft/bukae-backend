package com.java.bukae.security.oauth.dto;

import com.java.bukae.user.entity.User;
import lombok.Builder;

import java.util.Map;

/**
 * 각 소셜 플랫폼(Google, Naver, Kakao) 별로 상이한 응답 데이터를
 * 내부 시스템의 통일된 규격으로 변환하는 DTO 클래스.
 * <p>
 * <b>기술적 특징:</b>
 * <ul>
 * <li><b>Java 17 Record:</b> 데이터 불변성(Immutability) 보장 및 보일러플레이트 코드 감소.</li>
 * <li><b>Static Factory Method:</b> 인스턴스 생성을 캡슐화하고 소셜 타입별 로직 분리.</li>
 * </ul>
 */
@Builder
public record OAuthAttributes(
        Map<String, Object> attributes, // OAuth2User가 반환하는 원본 Map 데이터
        String nameAttributeKey,        // OAuth2 로그인 진행 시 키가 되는 필드값 (PK와 유사)
        String providerId,              // 소셜 플랫폼 내부 식별자 (Google sub, Naver id, Kakao id)
        String name,                    // 유저 실명 (또는 닉네임)
        String email,                   // 유저 이메일
        String picture,                 // 프로필 사진 URL
        String provider                 // 플랫폼 이름 (google, naver, kakao)
) {

    /**
     * 외부에서 호출되는 진입점 (Entry Point).
     * registrationId(플랫폼 이름)를 기반으로 적절한 빌더 메서드를 호출합니다.
     *
     * @param registrationId 소셜 서비스 ID (google, naver, kakao)
     * @param userNameAttributeName 로그인 시 PK가 되는 필드 (구글: sub, 네이버/카카오: id 등)
     * @param attributes 소셜 서비스로부터 받은 원본 유저 정보 JSON
     * @return 표준화된 OAuthAttributes 객체
     */
    public static OAuthAttributes of(String registrationId, String userNameAttributeName, Map<String, Object> attributes) {
        if ("naver".equals(registrationId)) {
            return ofNaver(registrationId, attributes);
        }
        if ("kakao".equals(registrationId)) {
            return ofKakao(registrationId, attributes);
        }
        return ofGoogle(registrationId, userNameAttributeName, attributes);
    }

    /**
     * Google 응답 데이터 매핑.
     * <p>
     * <b>구조 예시:</b>
     * <pre>
     * {
     * "sub": "103...",
     * "name": "Hong GilDong",
     * "email": "user@gmail.com",
     * "picture": "https://...",
     * ...
     * }
     * </pre>
     */
    private static OAuthAttributes ofGoogle(String provider, String attributeKey, Map<String, Object> attributes) {
        return OAuthAttributes.builder()
                .provider(provider)
                .attributes(attributes)
                .nameAttributeKey(attributeKey)
                .providerId(String.valueOf(attributes.get(attributeKey))) // key: "sub"
                .name((String) attributes.get("name"))
                .email((String) attributes.get("email"))
                .picture((String) attributes.get("picture"))
                .build();
    }

    /**
     * Naver 응답 데이터 매핑.
     * <p>
     * <b>특이사항:</b>
     * 네이버는 최상위 JSON이 아니라 "response"라는 키 내부에 실제 유저 정보가 담겨있습니다.
     * 따라서 `attributes` 필드에도 원본 전체가 아닌 "response" 내부 맵을 저장해야
     * 추후 UserPrincipal 등에서 접근하기 용이합니다.
     * <p>
     * <b>구조 예시:</b>
     * <pre>
     * {
     * "result code": "00",
     * "message": "success",
     * "response": {
     * "id": "327427...",
     * "email": "user@naver.com",
     * "name": "홍길동",
     * ...
     * }
     * }
     * </pre>
     */
    @SuppressWarnings("unchecked")
    private static OAuthAttributes ofNaver(String provider, Map<String, Object> attributes) {
        // "response" 키 내부의 Map 추출
        Map<String, Object> response = (Map<String, Object>) attributes.get("response");

        return OAuthAttributes.builder()
                .provider(provider)
                .attributes(response)       // [중요] 원본 전체가 아닌 response 내부 데이터만 보관
                .nameAttributeKey("id")
                .providerId((String) response.get("id"))
                .name((String) response.get("name"))
                .email((String) response.get("email"))
                .picture((String) response.get("profile_image"))
                .build();
    }

    /**
     * Kakao 응답 데이터 매핑.
     * <p>
     * <b>특이사항:</b>
     * 카카오는 구조가 가장 복잡합니다.
     * 1. `id` (회원번호)는 최상위에 존재 (Long 타입 주의)
     * 2. `kakao_account` 내부에 이메일 등 계정 정보 존재
     * 3. `kakao_account.profile` 내부에 닉네임, 프로필 사진 존재
     * <p>
     * <b>구조 예시:</b>
     * <pre>
     * {
     * "id": 123456789,
     * "connected_at": "...",
     * "kakao_account": {
     * "email": "user@kakao.com",
     * "profile": {
     * "nickname": "홍길동",
     * "profile_image_url": "http://..."
     * }
     * }
     * }
     * </pre>
     */
    @SuppressWarnings("unchecked")
    private static OAuthAttributes ofKakao(String provider, Map<String, Object> attributes) {
        Map<String, Object> kakaoAccount = (Map<String, Object>) attributes.get("kakao_account");
        Map<String, Object> profile = (Map<String, Object>) kakaoAccount.get("profile");

        return OAuthAttributes.builder()
                .provider(provider)
                .attributes(attributes)     // 카카오는 id가 최상위에 있으므로 전체 Map 보관
                .nameAttributeKey("id")
                // [주의] 카카오 id는 Long 타입으로 오지만, DB 호환성을 위해 String 으로 변환 저장
                .providerId(String.valueOf(attributes.get("id")))
                .name((String) profile.get("nickname"))
                .email((String) kakaoAccount.get("email"))
                .picture((String) profile.get("profile_image_url"))
                .build();
    }

    /**
     * User 엔티티 생성 (최초 가입 시점).
     * <p>
     * 이 메서드는 OAuth2UserProcessingService 에서 신규 유저를 DB에 저장할 때 호출됩니다.
     * 가입 후 Role 등 추가 설정은 서비스 레이어에서 처리합니다.
     *
     * @return 초기화된 User 엔티티
     */
    public User toEntity() {
        return User.builder()
                .name(name)
                .email(email)
                .profileImageUrl(picture)
                .provider(provider)
                .providerId(providerId) // 안전하게 추출된 ID 사용
                .build();
    }
}