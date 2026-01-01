package com.java.bukae.security.jwt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;

/**
 * 인증되지 않은 사용자(Unauthenticated)가 보호된 리소스에 접근할 때 호출되는 핸들러.
 * <p>
 * <b>역할:</b>
 * <ul>
 * <li>Spring Security 필터 체인에서 인증 실패(예: 토큰 없음, 유효하지 않은 서명 등)가 발생하면 실행됩니다.</li>
 * <li>기본 동작은 로그인 페이지로 리다이렉트하거나 403을 주지만, REST API 에서는 <b>401 Unauthorized</b>
 * 상태 코드와
 * <b>JSON 에러 응답</b>을 반환해야 하므로 이 클래스를 커스텀 구현합니다.</li>
 * </ul>
 * </p>
 * <p>
 * <b>주의:</b> 권한 부족(Forbidden, 403)은 {@code AccessDeniedHandler}에서 처리합니다. 이 클래스는
 * 오직 '로그인 안 됨' 상황만 처리합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

        private final ObjectMapper objectMapper;

        /**
         * 인증 예외 발생 시 클라이언트에게 보낼 응답을 생성합니다.
         *
         * @param request       HttpServletRequest
         * @param response      HttpServletResponse
         * @param authException 발생한 인증 예외 (원인 파악용)
         * @throws IOException 입출력 예외
         */
        @Override
        public void commence(
                        HttpServletRequest request,
                        HttpServletResponse response,
                        AuthenticationException authException) throws IOException {

                // 1. 에러 로그 기록 (운영 모니터링용)
                // 불필요한 알람을 방지하기 위해 ERROR 레벨보다는 WARN 이나 INFO가 적절할 수 있음
                log.warn("[Authentication Error] 인증 실패 - URI: {}, Message: {}",
                                request.getRequestURI(), authException.getMessage());

                // 2. 응답 설정
                // request 속성에 저장된 예외 정보를 확인하여 구체적인 에러 코드 결정
                Object exceptionObj = request.getAttribute("exception");
                ErrorCode errorCode;

                if (exceptionObj instanceof io.jsonwebtoken.ExpiredJwtException) {
                        errorCode = ErrorCode.TOKEN_EXPIRED;
                } else if (exceptionObj instanceof io.jsonwebtoken.JwtException) {
                        // 서명 불일치, 손상된 토큰 등 유효하지 않은 토큰
                        errorCode = ErrorCode.ACCESS_DENIED;
                } else {
                        // 토큰이 없는 경우 등
                        errorCode = ErrorCode.LOGIN_REQUIRED;
                }

                response.setStatus(errorCode.getStatus().value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding("UTF-8");

                // 3. 에러 응답 객체 생성
                // 프론트엔드 개발자와 약속된 공통 에러 포맷(ErrorResponse)을 사용합니다.
                ErrorResponse errorResponse = ErrorResponse.builder()
                                .timestamp(LocalDateTime.now())
                                .status(errorCode.getStatus().value())
                                .error(errorCode.getStatus().getReasonPhrase()) // "Unauthorized"
                                .message("인증이 필요합니다. (토큰이 없거나 만료되었습니다.)") // 사용자에게 보여줄 메시지
                                .path(request.getRequestURI())
                                .build();

                // 4. JSON 변환 및 출력
                // ObjectMapper를 사용하여 DTO를 JSON 문자열로 직렬화
                String jsonResponse = objectMapper.writeValueAsString(errorResponse);
                response.getWriter().write(jsonResponse);

                // flush()는 컨테이너가 처리하므로 필수는 아니지만, 명시적으로 작성하기도 함
                // response.getWriter().flush();
        }
}