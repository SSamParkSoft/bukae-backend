package com.java.bukae.security.oauth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * OAuth2 로그인 이후 이동할 프론트엔드 URI를 검증한다.
 *
 * <p>성공/실패 핸들러가 같은 기준을 사용해야 open redirect 정책이 드리프트되지 않는다.</p>
 */
@Component
public class OAuthRedirectValidator {

    private final List<String> authorizedRedirectUris;

    public OAuthRedirectValidator(@Value("${app.oauth2.authorized-redirect-uris}") List<String> authorizedRedirectUris) {
        this.authorizedRedirectUris = authorizedRedirectUris.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .toList();
    }

    public String resolveAuthorizedRedirectUri(Optional<String> requestedRedirectUri) {
        if (requestedRedirectUri.isPresent()) {
            String redirectUri = requestedRedirectUri.get();
            if (isAuthorizedRedirectUri(redirectUri)) {
                return redirectUri;
            }
            throw new BusinessException(ErrorCode.INVALID_REDIRECT_URI);
        }
        return getDefaultRedirectUri();
    }

    public String resolveAuthorizedRedirectUriOrDefault(Optional<String> requestedRedirectUri) {
        return requestedRedirectUri
                .filter(this::isAuthorizedRedirectUri)
                .orElseGet(this::getDefaultRedirectUri);
    }

    public boolean isAuthorizedRedirectUri(String redirectUri) {
        if (!StringUtils.hasText(redirectUri) || containsUnsafeCharacters(redirectUri)) {
            return false;
        }
        return authorizedRedirectUris.stream()
                .anyMatch(authorizedUri -> matchesAuthorizedUri(redirectUri.trim(), authorizedUri));
    }

    public String getDefaultRedirectUri() {
        return authorizedRedirectUris.stream()
                .filter(StringUtils::hasText)
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.SERVER_CONFIG_ERROR));
    }

    private boolean matchesAuthorizedUri(String candidate, String authorizedUri) {
        if (isRelativeUri(candidate) || isRelativeUri(authorizedUri)) {
            return isSafeRelativeUri(candidate)
                    && isSafeRelativeUri(authorizedUri)
                    && Objects.equals(candidate, authorizedUri);
        }
        try {
            URI candidateUri = URI.create(candidate);
            URI allowedUri = URI.create(authorizedUri);
            return isSupportedAbsoluteUri(candidateUri)
                    && isSupportedAbsoluteUri(allowedUri)
                    && equalsIgnoreCase(candidateUri.getScheme(), allowedUri.getScheme())
                    && equalsIgnoreCase(candidateUri.getHost(), allowedUri.getHost())
                    && candidateUri.getPort() == allowedUri.getPort()
                    && Objects.equals(candidateUri.getRawPath(), allowedUri.getRawPath())
                    && Objects.equals(candidateUri.getRawQuery(), allowedUri.getRawQuery())
                    && Objects.equals(candidateUri.getRawFragment(), allowedUri.getRawFragment());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean isSupportedAbsoluteUri(URI uri) {
        return uri.isAbsolute()
                && uri.getHost() != null
                && uri.getUserInfo() == null
                && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
    }

    private boolean isRelativeUri(String uri) {
        return uri.startsWith("/");
    }

    private boolean isSafeRelativeUri(String uri) {
        return uri.startsWith("/")
                && !uri.startsWith("//")
                && !uri.startsWith("/\\")
                && !uri.contains("\\");
    }

    private boolean containsUnsafeCharacters(String uri) {
        return uri.chars().anyMatch(ch -> Character.isISOControl(ch) || Character.isWhitespace(ch));
    }

    private boolean equalsIgnoreCase(String left, String right) {
        return left != null
                && right != null
                && left.toLowerCase(Locale.ROOT).equals(right.toLowerCase(Locale.ROOT));
    }
}
