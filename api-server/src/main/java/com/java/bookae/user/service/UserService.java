package com.java.bookae.user.service;

import com.java.bookae.email.entity.EmailVerification;
import com.java.bookae.email.repository.EmailVerificationRepository;
import com.java.bookae.user.dto.LoginRequest;
import com.java.bookae.user.dto.SignUpRequest;
import com.java.bookae.user.dto.TokenResponse;
import com.java.bookae.user.entity.User;
import com.java.bookae.user.repository.UserRepository;
import com.java.bookae.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Optional;

/**
 * 사용자 관련 비즈니스 로직을 처리하는 서비스 클래스입니다.
 * 회원가입, 로그인, 이메일 인증 등의 기능을 제공합니다.
 */
@Service // Spring 서비스 빈으로 등록합니다.
@RequiredArgsConstructor // final 필드에 대한 생성자를 자동으로 생성합니다.
@Transactional // 클래스 내 모든 메서드에 트랜잭션 기능을 적용합니다.
public class UserService {

    private final UserRepository userRepository; // 사용자 데이터 접근을 위한 Repository 주입
    private final PasswordEncoder passwordEncoder; // 비밀번호 암호화를 위한 PasswordEncoder 주입
    private final AuthenticationManager authenticationManager; // 사용자 인증을 위한 AuthenticationManager 주입
    private final JwtTokenProvider tokenProvider; // JWT 토큰 생성 및 관리를 위한 Provider 주입

    /**
     * 새로운 사용자를 등록합니다.
     * @param signUpRequest 회원가입 요청 DTO (이메일, 비밀번호, 이름 포함)
     * @return 등록된 사용자 엔티티
     * @throws IllegalArgumentException 이미 사용 중인 이메일 주소일 경우 발생
     */
    public User registerUser(SignUpRequest signUpRequest) {
        // 이메일 중복 여부를 확인합니다.
        if (userRepository.existsByEmail(signUpRequest.getEmail())) {
            // TODO: 이 경우를 위한 특정 예외 클래스를 생성하는 것이 좋습니다.
            throw new IllegalArgumentException("Email Address already in use!");
        }

        // User 엔티티를 빌더 패턴을 사용하여 생성합니다.
        User user = User.builder()
                .name(signUpRequest.getName()) // 사용자 이름 설정
                .email(signUpRequest.getEmail()) // 사용자 이메일 설정
                .password(passwordEncoder.encode(signUpRequest.getPassword())) // 비밀번호를 암호화하여 설정
                .roles(Collections.singletonList("ROLE_USER")) // 기본 역할로 "ROLE_USER" 부여
                .build();

        return userRepository.save(user); // 데이터베이스에 사용자 정보를 저장하고 반환합니다.
    }

    /**
     * 사용자 로그인을 처리하고, 성공 시 Access Token과 Refresh Token을 발급합니다.
     * @param loginRequest 로그인 요청 DTO (이메일, 비밀번호 포함)
     * @return 발급된 Access Token과 Refresh Token을 포함하는 TokenResponse DTO
     */
    public TokenResponse loginUser(LoginRequest loginRequest) {
        // AuthenticationManager를 사용하여 사용자 인증을 시도합니다.
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        loginRequest.getEmail(),
                        loginRequest.getPassword()
                )
        );

        // 인증된 사용자 정보를 가져옵니다.
        User user = (User) authentication.getPrincipal();

        // 인증에 성공하면 JwtTokenProvider를 사용하여 Access Token을 생성합니다.
        String accessToken = tokenProvider.generateAccessToken(authentication);
        // Refresh Token을 생성합니다.
        String refreshToken = tokenProvider.generateRefreshToken(authentication);

        // 생성된 토큰들을 TokenResponse DTO에 담아 반환합니다.
        return new TokenResponse(accessToken, refreshToken);
    }
}
