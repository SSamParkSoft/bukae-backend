package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;

    /**
     * 이메일로 사용자를 조회합니다.
     * (OAuth2 로그인 시, 기존 회원인지 확인하기 위해 필수 사용)
     */
    public User getByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

    /**
     * ID(UUID)로 사용자를 조회합니다.
     * (JWT 필터 인증, 토큰 재발급 등에서 필수 사용)
     */
    public User getById(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

    /**
     * 사용자 정보를 저장하거나 업데이트합니다.
     * (소셜 로그인 시 신규 가입 또는 프로필 갱신 용도)
     */
    @Transactional
    public User saveOrUpdate(User user) {
        return userRepository.save(user);
    }
}