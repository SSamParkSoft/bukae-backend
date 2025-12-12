package com.java.bukae.user.service;

import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.user.dto.LoginRequest;
import com.java.bukae.user.dto.SignUpRequest;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.dto.UserResponse;
import com.java.bukae.user.entity.Role;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true) // 읽기 전용 트랜잭션을 기본으로 설정 (성능 최적화)
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;

    /**
     * 새로운 사용자를 등록합니다. (이메일 회원가입)
     * @param signUpRequest 회원가입 요청 DTO
     * @return 등록된 사용자 정보 DTO (UserResponse)
     */
    @Transactional // 쓰기 작업이므로 readOnly = false (기본값)
    public UserResponse registerUser(SignUpRequest signUpRequest) {
        // 1. 이메일 중복 검사
        if (userRepository.findByEmail(signUpRequest.getEmail()).isPresent()) {
            throw new IllegalArgumentException("이미 가입된 이메일 주소입니다.");
        }

        // 2. User 엔티티 생성
        User user = User.builder()
                .email(signUpRequest.getEmail())
                .password(passwordEncoder.encode(signUpRequest.getPassword())) // 비밀번호 암호화
                .name(signUpRequest.getName())
                .provider(null) // 이메일 가입이므로 null
                .providerId(null)
                .build();

        // 3. 기본 권한(USER) 부여 - Enum 사용
        user.addRole(Role.USER);

        // 4. 저장 및 DTO 변환 반환
        User savedUser = userRepository.save(user);
        log.info("신규 회원 가입: {}", savedUser.getEmail());

        return UserResponse.from(savedUser);
    }

    /**
     * 사용자 로그인을 처리하고 JWT 토큰을 발급합니다.
     * @param loginRequest 로그인 요청 DTO
     * @return Access/Refresh Token
     */
    @Transactional // Refresh Token 저장 로직 등이 추가될 수 있으므로 Transactional 유지
    public TokenResponse loginUser(LoginRequest loginRequest) {
        // 1. 인증 시도 (AuthenticationManager가 UserDetailsService를 호출하여 검증)
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        loginRequest.getEmail(),
                        loginRequest.getPassword()
                )
        );

        // 2. 인증 정보로 토큰 생성
        String accessToken = tokenProvider.generateAccessToken(authentication);
        String refreshToken = tokenProvider.generateRefreshToken(authentication);

        log.info("로그인 성공: {}", loginRequest.getEmail());

        // 3. 응답 DTO 반환
        return TokenResponse.of(accessToken, refreshToken);
    }
}