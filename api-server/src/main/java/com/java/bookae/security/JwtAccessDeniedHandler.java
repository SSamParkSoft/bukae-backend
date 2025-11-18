package com.java.bookae.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bookae.exception.ErrorResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;

/**
 * Spring Security 인가(Authorization) 과정에서 인증은 되었지만,
 * 해당 리소스에 접근할 권한이 없는 사용자가 접근을 시도할 때 호출됩니다.
 * 이 클래스는 403 Forbidden 응답을 JSON 형태로 클라이언트에게 전달하는 역할을 합니다.
 */
@Slf4j // Lombok을 사용하여 로깅을 위한 'log' 객체를 자동 생성합니다.
@Component // Spring 컨테이너에 의해 관리되는 빈으로 등록합니다.
@RequiredArgsConstructor
public class JwtAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    /**
     * 권한이 없는 사용자가 보호된 리소스에 접근을 시도할 때 호출되는 메서드입니다.
     * @param request HTTP 요청 객체
     * @param response HTTP 응답 객체
     * @param accessDeniedException 발생한 인가 예외
     * @throws IOException 응답 작성 중 발생할 수 있는 예외
     * @throws ServletException 서블릿 관련 예외
     */
    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException, ServletException {
        // 인가 실패 로그를 기록합니다.
        log.error("접근 거부 에러: {}", accessDeniedException.getMessage());

        // 응답 상태 코드를 403 Forbidden으로 설정합니다.
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        // 응답의 Content-Type을 JSON으로 설정합니다.
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);

        // 클라이언트에게 보낼 에러 응답 객체를 생성합니다.
        ErrorResponse errorResponse = new ErrorResponse(
                LocalDateTime.now(), // 현재 시간
                HttpStatus.FORBIDDEN.value(), // HTTP 상태 코드 (403)
                "Access Denied", // 에러 유형
                accessDeniedException.getMessage(), // 인가 예외 메시지
                request.getRequestURI() // 요청 URI
        );

        // 에러 응답 객체를 JSON 문자열로 변환하여 응답 본문에 작성합니다.
        response.getWriter().write(objectMapper.writeValueAsString(errorResponse));
    }
}
