package com.java.bukae.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.CommonsRequestLoggingFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * <h2>웹 MVC 인프라 및 요청 로깅 설정</h2>
 * <p>
 * 애플리케이션의 웹 계층 동작을 정의하며, HTTP 요청의 추적 가능성(Observability)을 확보합니다.
 * </p>
 * <b>주요 설계 결정:</b>
 * <ul>
 * <li><b>Logging:</b> 표준 CommonsRequestLoggingFilter를 사용하여 디버깅 생산성 향상</li>
 * </ul>
 *
 * @version 1.0ㄴ
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * <h3>HTTP 요청 로깅 필터 설정</h3>
     * <p>
     * 들어오는 모든 HTTP 요청의 메타데이터와 바디(Payload)를 로그로 남깁니다.
     * </p>
     * <b>💡 운영 참고사항 (Operation Tips):</b>
     * <ul>
     * <li>본 필터는 로그 레벨이 <b>DEBUG</b>일 때만 출력됩니다. (e.g., logging.level.web=DEBUG)</li>
     * <li>로그 패턴: `[HTTP Request] uri=/api...;payload={...}` 형태로 출력됩니다.</li>
     * </ul>
     *
     * <b>⚠️ 보안 주의사항 (Security Warning):</b>
     * <ul>
     * <li><b>Header 로깅 금지:</b> JWT 등 인증 토큰 유출 방지를 위해 includeHeaders는 항상 false 유지</li>
     * <li><b>Payload 로깅 주의:</b> 로그인/회원가입 시 민감 정보가 노출될 수 있으므로 운영 환경에서는
     * MaxPayloadLength를 0으로 설정하거나 별도의 마스킹 필터 도입을 권장함</li>
     * </ul>
     */
    @Bean
    public CommonsRequestLoggingFilter requestLoggingFilter() {
        CommonsRequestLoggingFilter loggingFilter = new CommonsRequestLoggingFilter();

        loggingFilter.setIncludeQueryString(true);   // 쿼리 스트링(?id=1) 포함 여부
        loggingFilter.setIncludePayload(true);       // Request Body 포함 여부 (디버깅 시 매우 유용)
        loggingFilter.setIncludeHeaders(false);      // [보안] 인증 헤더 로깅 차단 (필수)
        loggingFilter.setMaxPayloadLength(1000);     // 대용량 페이로드로 인한 로그 가독성 저하 방지
        loggingFilter.setAfterMessagePrefix("[HTTP Request] "); // 로그 검색용 프리픽스

        return loggingFilter;
    }
}