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

import java.security.NoSuchAlgorithmException;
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

    /**
     * [회원가입용] 인증 이메일 발송
     * 이미 가입된 이메일인지 확인 후 발송합니다.
     */
    @Transactional
    public void sendJoinVerification(String email) {
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("이미 가입된 이메일입니다.");
        }
        sendVerificationCode(email, "Bukae 회원가입 인증 코드");
    }

    /**
     * [비밀번호 찾기용] 인증 이메일 발송
     * 가입된 회원이 존재하는지 확인 후 발송합니다.
     */
    @Transactional
    public void sendPasswordResetVerification(String email) {
        if (!userRepository.existsByEmail(email)) {
            throw new ResourceNotFoundException("해당 이메일로 가입된 정보가 없습니다.");
        }
        sendVerificationCode(email, "Bukae 비밀번호 재설정 인증 코드");
    }

    /**
     * 실제 인증 코드 생성 및 발송 로직 (내부 사용)
     */
    private void sendVerificationCode(String email, String subject) {
        String code = generateSixDigitCode();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(expirationTimeMinutes);

        EmailVerification verification = EmailVerification.builder()
                .email(email)
                .code(code)
                .expiresAt(expiresAt)
                .build();

        emailVerificationRepository.save(verification);

        // 비동기 이메일 발송
        emailSender.sendEmailAsync(email, code);
    }

    @Transactional
    public void verifyEmail(String email, String code) {
        // DB 에서 해당 이메일로 발송된 가장 최신의 인증 정보를 조회합니다.
        EmailVerification verification = emailVerificationRepository.findFirstByEmailOrderByExpiresAtDesc(email)
                .orElseThrow(() -> new InvalidVerificationCodeException("인증 코드가 발급되지 않았습니다."));

        // 만료 시간이 현재 시간 이전인지 확인 (만료 여부 체크)
        if (verification.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new ExpiredVerificationCodeException("인증 코드가 만료되었습니다.");
        }

        // DB에 저장된 코드와 사용자가 입력한 코드가 일치하는지 확인
        if (!verification.getCode().equals(code)) {
            throw new InvalidVerificationCodeException("인증 코드가 일치하지 않습니다.");
        }

        // 성공적으로 인증되었으므로 사용된 인증 정보는 삭제합니다.
        emailVerificationRepository.delete(verification);
    }

    /**
     * 6자리 랜덤 숫자 인증 코드를 생성합니다.
     */
    private String generateSixDigitCode() {
        try {
            SecureRandom random = SecureRandom.getInstanceStrong();
            int number = random.nextInt(900000) + 100000;
            return String.valueOf(number);
        } catch (NoSuchAlgorithmException e) {
            log.warn("SecureRandom 실패. Math.random()으로 대체합니다.");
            int number = (int) (Math.random() * 900000) + 100000;
            return String.valueOf(number);
        }
    }

    /**
     * 매시간 만료된 인증 코드를 삭제하는 스케줄링 작업.
     */
    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void cleanupExpiredVerificationCodes() {
        emailVerificationRepository.deleteByExpiresAtBefore(LocalDateTime.now());
    }
}