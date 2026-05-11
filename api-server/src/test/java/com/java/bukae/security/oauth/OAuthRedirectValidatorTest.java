package com.java.bukae.security.oauth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OAuthRedirectValidatorTest {

    private final OAuthRedirectValidator validator = new OAuthRedirectValidator(List.of(
            "https://bukae.co.kr/oauth/redirect",
            "https://www.bukae.co.kr/oauth/redirect",
            "http://localhost:3000/oauth/redirect",
            "/oauth/local-callback"
    ));

    @Test
    @DisplayName("allowlist와 완전히 일치하는 redirect URI만 허용한다")
    void isAuthorizedRedirectUri_shouldAllowExactMatchOnly() {
        assertThat(validator.isAuthorizedRedirectUri("https://bukae.co.kr/oauth/redirect")).isTrue();
        assertThat(validator.isAuthorizedRedirectUri("https://www.bukae.co.kr/oauth/redirect")).isTrue();
        assertThat(validator.isAuthorizedRedirectUri("http://localhost:3000/oauth/redirect")).isTrue();

        assertThat(validator.isAuthorizedRedirectUri("http://bukae.co.kr/oauth/redirect")).isFalse();
        assertThat(validator.isAuthorizedRedirectUri("https://bukae.co.kr/oauth/redirect/extra")).isFalse();
        assertThat(validator.isAuthorizedRedirectUri("https://bukae.co.kr:443/oauth/redirect")).isFalse();
        assertThat(validator.isAuthorizedRedirectUri("https://evil.com/oauth/redirect")).isFalse();
    }

    @Test
    @DisplayName("query와 fragment가 있는 redirect URI도 allowlist와 완전히 일치해야 허용한다")
    void isAuthorizedRedirectUri_shouldRequireExactQueryAndFragmentMatch() {
        OAuthRedirectValidator queryValidator = new OAuthRedirectValidator(List.of(
                "https://bukae.co.kr/oauth/redirect?source=google#done"
        ));

        assertThat(queryValidator.isAuthorizedRedirectUri(
                "https://bukae.co.kr/oauth/redirect?source=google#done"
        )).isTrue();
        assertThat(queryValidator.isAuthorizedRedirectUri(
                "https://bukae.co.kr/oauth/redirect?source=kakao#done"
        )).isFalse();
        assertThat(queryValidator.isAuthorizedRedirectUri(
                "https://bukae.co.kr/oauth/redirect?source=google#other"
        )).isFalse();
        assertThat(queryValidator.isAuthorizedRedirectUri(
                "https://bukae.co.kr/oauth/redirect?source=google"
        )).isFalse();
    }

    @Test
    @DisplayName("안전하지 않은 상대 경로와 URL 형태를 차단한다")
    void isAuthorizedRedirectUri_shouldRejectUnsafeRelativeAndMalformedUri() {
        assertThat(validator.isAuthorizedRedirectUri("/oauth/local-callback")).isTrue();

        assertThat(validator.isAuthorizedRedirectUri("//evil.com")).isFalse();
        assertThat(validator.isAuthorizedRedirectUri("/\\evil.com")).isFalse();
        assertThat(validator.isAuthorizedRedirectUri("/oauth/local-callback\nhttps://evil.com")).isFalse();
        assertThat(validator.isAuthorizedRedirectUri(" https://bukae.co.kr/oauth/redirect")).isFalse();
    }

    @Test
    @DisplayName("요청 redirect URI가 없으면 기본 allowlist 첫 번째 값을 사용한다")
    void resolveAuthorizedRedirectUri_shouldUseDefaultWhenMissing() {
        assertThat(validator.resolveAuthorizedRedirectUri(Optional.empty()))
                .isEqualTo("https://bukae.co.kr/oauth/redirect");
    }

    @Test
    @DisplayName("성공 핸들러용 검증은 허용되지 않은 redirect URI를 예외로 차단한다")
    void resolveAuthorizedRedirectUri_shouldThrowWhenInvalid() {
        assertThatThrownBy(() -> validator.resolveAuthorizedRedirectUri(Optional.of("https://evil.com/callback")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REDIRECT_URI);
    }

    @Test
    @DisplayName("실패 핸들러용 검증은 허용되지 않은 redirect URI를 기본값으로 대체한다")
    void resolveAuthorizedRedirectUriOrDefault_shouldFallbackWhenInvalid() {
        assertThat(validator.resolveAuthorizedRedirectUriOrDefault(Optional.of("https://evil.com/callback")))
                .isEqualTo("https://bukae.co.kr/oauth/redirect");
    }
}
