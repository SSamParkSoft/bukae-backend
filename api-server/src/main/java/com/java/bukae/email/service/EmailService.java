package com.java.bukae.email.service;

import com.java.bukae.email.entity.EmailVerification;
import com.java.bukae.email.repository.EmailVerificationRepository;
import com.java.bukae.email.exception.ExpiredVerificationCodeException;
import com.java.bukae.email.exception.InvalidVerificationCodeException;
import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final EmailVerificationRepository emailVerificationRepository;
    private final UserRepository userRepository;
    private final EmailSender emailSender;

    @Value("${app.email.verification-code-expiration-minutes}")
    private long expirationTimeMinutes;

    // [보안] Linux 환경 Blocking 방지를 위해 new SecureRandom() 사용
    private static final SecureRandom secureRandom = new SecureRandom();

    /**
     * [회원가입용] 인증 이메일 발송
     */
    @Transactional
    public void sendJoinVerification(String email) {
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("이미 가입된 이메일입니다.");
        }
        sendVerificationCode(email, "[Bukae] 회원가입 인증 코드입니다.");
    }

    /**
     * [비밀번호 찾기용] 인증 이메일 발송
     */
    @Transactional
    public void sendPasswordResetVerification(String email) {
        if (!userRepository.existsByEmail(email)) {
            throw new ResourceNotFoundException("해당 이메일로 가입된 정보가 없습니다.");
        }
        sendVerificationCode(email, "[Bukae] 비밀번호 재설정 인증 코드입니다.");
    }

    /**
     * 인증 코드 생성 및 저장, 메일 발송 (공통 로직)
     */
    private void sendVerificationCode(String email, String subject) {
        String code = generateSixDigitCode();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(expirationTimeMinutes);

        // 기존 인증 정보가 있으면 업데이트, 없으면 새로 생성 (이메일당 1개 유지)
        EmailVerification verification = emailVerificationRepository.findByEmail(email)
                .orElse(EmailVerification.builder()
                        .email(email)
                        .code(code)
                        .expiresAt(expiresAt)
                        .build());
        
        // 기존 객체라면 코드와 만료시간 갱신 및 인증 상태 초기화
        if (verification.getId() != null) {
            verification.updateCode(code, expiresAt);
        }

        emailVerificationRepository.save(verification);

        // 비동기 이메일 발송 (제목 전달)
        emailSender.sendEmailAsync(email, subject, code);
    }

    /**
     * 이메일 인증 코드 검증
     * 성공 시 DB 데이터를 삭제하지 않고 'verified=true'로 상태를 변경합니다.
     */
    @Transactional
    public void verifyEmail(String email, String code) {
        EmailVerification verification = emailVerificationRepository.findByEmail(email)
                .orElseThrow(() -> new InvalidVerificationCodeException("인증 요청 내역이 없습니다."));

        // 만료 시간 체크
        if (verification.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new ExpiredVerificationCodeException("인증 코드가 만료되었습니다. 다시 요청해주세요.");
        }

        // 코드 일치 여부 체크
        if (!verification.getCode().equals(code)) {
            throw new InvalidVerificationCodeException("인증 코드가 일치하지 않습니다.");
        }

        // [중요] 인증 성공 처리 (상태 변경)
        // 이후 회원가입 API에서 이 이메일의 verified 상태를 확인해야 함
        verification.confirmVerification();
        
        log.info("이메일 인증 성공: {}", email);
    }

    /**
     * 6자리 랜덤 숫자 인증 코드 생성
     */
    private String generateSixDigitCode() {
        int number = secureRandom.nextInt(900000) + 100000;
        return String.valueOf(number);
    }

    /**
     * 매시간 정각에 만료된 인증 정보 삭제 (DB 정리)
     */
    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void cleanupExpiredVerificationCodes() {
        log.info("만료된 이메일 인증 데이터 정리 시작...");
        emailVerificationRepository.deleteByExpiresAtBefore(LocalDateTime.now());
    }
}