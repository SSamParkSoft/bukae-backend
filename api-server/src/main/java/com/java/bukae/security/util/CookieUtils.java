package com.java.bukae.security.util;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * 클라이언트(브라우저)의 쿠키를 관리하기 위한 유틸리티 클래스.
 * <p>
 * 주로 OAuth2 인증 흐름에서 인증 요청 정보(Authorization Request)와 리다이렉트 URI를
 * Stateless 하게 유지하기 위해 쿠키를 저장/조회/삭제하는 기능을 제공합니다.
 * </p>
 * *
 * <ul>
 * <li>보안을 위해 HttpOnly, Secure 속성을 기본적으로 적용합니다.</li>
 * <li>최신 브라우저의 보안 정책(SameSite)에 대응하기 위해 ResponseCookie를 사용합니다.</li>
 * <li>객체 직렬화/역직렬화를 통해 복잡한 객체를 쿠키 값으로 변환합니다.</li>
 * </ul>
 */
@Component
public class CookieUtils {

    private static final String COOKIE_PATH = "/";
    private static final String DEFAULT_SAME_SITE_POLICY = "Lax";
    private static final String COOKIE_SAME_SITE_ENV = "APP_COOKIE_SAME_SITE";
    private static final String COOKIE_SECURE_ENV = "APP_COOKIE_SECURE";
    private static volatile String configuredSameSitePolicy;
    private static volatile String configuredSecurePolicy;
    private static volatile String sameSiteOverrideForTest;
    private static volatile Boolean secureOverrideForTest;

    /**
     * HTTP 요청(Request)에서 특정 이름의 쿠키를 조회합니다.
     *
     * @param request HttpServletRequest 객체
     * @param name    찾고자 하는 쿠키의 이름 (Key)
     * @return 쿠키가 존재하면 {@link Optional}로 감싸서 반환, 없으면 {@link Optional#empty()} 반환
     */
    public static Optional<Cookie> getCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null && cookies.length > 0) {
            for (Cookie cookie : cookies) {
                if (cookie.getName().equals(name)) {
                    return Optional.of(cookie);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * HTTP 응답(Response)에 보안 설정이 적용된 쿠키를 추가합니다.
     * <p>
     * <b>보안 설정 상세:</b>
     * <ul>
     * <li><b>HttpOnly:</b> true (자바스크립트를 통한 접근 차단, XSS 방지)</li>
     * <li><b>Secure:</b> true (HTTPS 연결에서만 전송, 로컬 개발 시 주의 필요)</li>
     * <li><b>Path:</b> "/" (도메인 전역에서 접근 가능)</li>
     * <li><b>SameSite:</b> 기본 Lax, cross-site 개발 환경은 APP_COOKIE_SAME_SITE=None으로 전환 가능</li>
     * </ul>
     * </p>
     *
     * @param response HttpServletResponse 객체
     * @param name     쿠키 이름
     * @param value    쿠키 값 (String)
     * @param maxAge   쿠키 만료 시간 (초 단위)
     */
    public static void addCookie(HttpServletRequest request, HttpServletResponse response, String name, String value,
            long maxAge) {
        // Spring의 ResponseCookie 빌더를 사용하여 SameSite 속성 등 최신 보안 표준을 준수합니다.
        // 기존 new Cookie() 방식은 SameSite 설정을 지원하지 않아 크롬 등 최신 브라우저에서 이슈가 발생할 수 있습니다.
        String sameSite = resolveSameSitePolicy();
        boolean secure = shouldUseSecureCookies(request, sameSite);
        ResponseCookie cookie = ResponseCookie.from(Objects.requireNonNull(name), value)
                .path(COOKIE_PATH)
                .httpOnly(true)
                .secure(secure)
                .maxAge(maxAge)
                .sameSite(sameSite) // OAuth2 리다이렉트 시 쿠키 유지를 위해 Lax 또는 None(Secure 필수) 사용
                .build();

        response.addHeader("Set-Cookie", cookie.toString());
    }

    /**
     * 특정 쿠키를 삭제합니다.
     * <p>
     * 실제로 쿠키를 물리적으로 삭제하는 API는 없으므로,
     * 만료 시간(Max-Age)을 0으로 설정하여 브라우저가 즉시 파기하도록 유도합니다.
     * </p>
     *
     * @param request  HttpServletRequest 객체 (쿠키 존재 확인용)
     * @param response HttpServletResponse 객체 (삭제 요청 전송용)
     * @param name     삭제할 쿠키 이름
     */
    public static void deleteCookie(HttpServletRequest request, HttpServletResponse response, String name) {
        // 삭제 시에도 생성 시와 동일한 속성(Path, Secure, SameSite 등)을 가져야 정상적으로 덮어씌워집니다.
        String sameSite = resolveSameSitePolicy();
        boolean secure = shouldUseSecureCookies(request, sameSite);
        ResponseCookie deleteCookie = ResponseCookie.from(Objects.requireNonNull(name), "")
                .path(COOKIE_PATH)
                .maxAge(0) // 즉시 만료
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .build();

        response.addHeader("Set-Cookie", deleteCookie.toString());
    }

    private static boolean shouldUseSecureCookies(HttpServletRequest request, String sameSite) {
        if ("None".equalsIgnoreCase(sameSite)) {
            return true;
        }
        Boolean configuredSecure = resolveConfiguredSecure();
        if (configuredSecure != null) {
            return configuredSecure;
        }
        if (request == null) {
            return true;
        }
        if (request.isSecure()) {
            return true;
        }
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        return forwardedProto != null && forwardedProto.equalsIgnoreCase("https");
    }

    private static String resolveSameSitePolicy() {
        String configured = firstText(
                sameSiteOverrideForTest,
                configuredSameSitePolicy,
                System.getProperty("app.cookie.same-site"),
                System.getenv(COOKIE_SAME_SITE_ENV));
        if (configured == null) {
            return DEFAULT_SAME_SITE_POLICY;
        }
        return switch (configured.trim().toLowerCase()) {
            case "strict" -> "Strict";
            case "none" -> "None";
            default -> DEFAULT_SAME_SITE_POLICY;
        };
    }

    private static Boolean resolveConfiguredSecure() {
        if (secureOverrideForTest != null) {
            return secureOverrideForTest;
        }
        String configured = firstText(
                configuredSecurePolicy,
                System.getProperty("app.cookie.secure"),
                System.getenv(COOKIE_SECURE_ENV));
        if (configured == null || configured.equalsIgnoreCase("auto")) {
            return null;
        }
        return Boolean.parseBoolean(configured);
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    static void configureForTest(String sameSite, Boolean secure) {
        sameSiteOverrideForTest = sameSite;
        secureOverrideForTest = secure;
    }

    static void resetConfigurationForTest() {
        sameSiteOverrideForTest = null;
        secureOverrideForTest = null;
        configuredSameSitePolicy = null;
        configuredSecurePolicy = null;
        System.clearProperty("app.cookie.same-site");
        System.clearProperty("app.cookie.secure");
    }

    @Value("${app.cookie.same-site:Lax}")
    void setConfiguredSameSitePolicy(String sameSitePolicy) {
        configuredSameSitePolicy = sameSitePolicy;
    }

    @Value("${app.cookie.secure:auto}")
    void setConfiguredSecurePolicy(String securePolicy) {
        configuredSecurePolicy = securePolicy;
    }

    /**
     * 객체를 직렬화(Serialization)하여 쿠키 값으로 사용할 수 있는 Base64 문자열로 변환합니다.
     * <p>
     * <b>[Refactoring]</b><br>
     * Spring의 SerializationUtils(Deprecated) 대신 표준 Java IO를 사용합니다.
     * </p>
     *
     * @param object 직렬화할 객체
     * @return URL Safe Base64로 인코딩된 직렬화 문자열
     */
    public static String serialize(Object object) {
        if (object == null) {
            return null;
        }
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream();
                ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(object);
            return Base64.getUrlEncoder().encodeToString(bos.toByteArray());
        } catch (Exception e) {
            throw new IllegalArgumentException("객체 직렬화 중 오류 발생: " + e.getMessage(), e);
        }
    }

    /**
     * 쿠키에 저장된 Base64 문자열을 읽어 원본 객체로 역직렬화(Deserialization)합니다.
     *
     * @param cookie 값을 읽을 쿠키 객체
     * @param cls    반환할 객체의 클래스 타입
     * @param <T>    제네릭 타입
     * @return 역직렬화된 객체
     */
    public static <T> T deserialize(Cookie cookie, Class<T> cls) {
        if (cookie == null || cookie.getValue() == null) {
            return null;
        }
        try (ByteArrayInputStream bis = new ByteArrayInputStream(
                Base64.getUrlDecoder().decode(cookie.getValue()));
                ObjectInputStream ois = new ObjectInputStream(bis)) {
            return cls.cast(ois.readObject());
        } catch (Exception e) {
            throw new IllegalArgumentException("객체 역직렬화 중 오류 발생: " + e.getMessage(), e);
        }
    }
}
