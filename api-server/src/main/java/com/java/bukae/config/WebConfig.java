package com.java.bukae.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.CommonsRequestLoggingFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 웹 MVC 전반에 대한 설정 클래스.
 * <p>
 * <b>주요 역할:</b>
 * <ul>
 * <li><b>CORS (Cross-Origin Resource Sharing):</b> 프론트엔드 도메인에서의 API 접근 허용 설정.</li>
 * <li><b>Request Logging:</b> 들어오는 HTTP 요청에 대한 디버깅 로그 설정 (보안 고려).</li>
 * </ul>
 * </p>
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * [HTTP 요청 로깅 필터]
     * <p>
     * 개발 및 운영 단계에서 들어오는 요청을 추적하기 위한 로깅 필터입니다.
     * <br>
     * <b>⚠️ 보안 주의사항 (Security Warning):</b>
     * <ul>
     * <li><b>Headers (False):</b> `Authorization` 헤더(JWT 토큰) 등 민감 정보가 포함될 수 있어 로그에 남기지 않습니다.</li>
     * <li><b>Payload (True/Warning):</b> Body 내용을 로깅합니다. 단, 로그인(`/login`) 요청 시
     * 비밀번호가 평문으로 로그 파일에 남을 수 있으므로, <b>운영(Prod) 환경에서는 `false`로 끄거나</b>,
     * 별도의 필터를 구현하여 민감 필드(password, rrn 등)를 마스킹해야 합니다.</li>
     * </ul>
     * </p>
     */
    @Bean
    public CommonsRequestLoggingFilter requestLoggingFilter() {
        CommonsRequestLoggingFilter loggingFilter = new CommonsRequestLoggingFilter();

        loggingFilter.setIncludeQueryString(true); // URL 파라미터 로깅 (?key=value)
        loggingFilter.setIncludePayload(true);     // Body 로깅 (운영 시 주의!)
        loggingFilter.setIncludeHeaders(false);    // [보안] 헤더(인증 토큰) 로깅 방지
        loggingFilter.setMaxPayloadLength(1000);   // 너무 긴 로그 방지 (1000자 제한)
        loggingFilter.setAfterMessagePrefix("[HTTP Request] "); // 로그 검색을 위한 접두사

        return loggingFilter;
    }
}