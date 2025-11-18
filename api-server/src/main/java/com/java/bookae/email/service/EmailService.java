package com.java.bookae.email.service;

import com.java.bookae.email.entity.EmailVerification;
import com.java.bookae.email.repository.EmailVerificationRepository;
import com.java.bookae.email.exception.EmailSendingException;
import com.java.bookae.email.exception.ExpiredVerificationCodeException;
import com.java.bookae.email.exception.InvalidVerificationCodeException;
import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.user.repository.UserRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;

/**
 * 이메일 발송 관련 비즈니스 로직을 처리하는 서비스입니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender; // Spring의 메일 발송 인터페이스
    private final EmailVerificationRepository emailVerificationRepository; // DB에 인증 정보를 저장하기 위한 리포지토리
    private final UserRepository userRepository;

    // application.properties에서 발신자 이메일 주소를 주입받습니다.
    @Value("${spring.mail.username}")
    private String senderEmail;

    @Value("${app.email.verification-code-expiration-minutes}")
    private long expirationTimeMinutes; // 인증 코드 유효 시간 (분)

    /**
     * 지정된 이메일 주소로 인증 코드를 발송하고, 인증 정보를 DB에 저장합니다.
     * @param email 인증 코드를 받을 이메일 주소
     */
    @Transactional
    public void sendVerificationEmail(String email) {
        userRepository.findByEmail(email).orElseThrow(() -> new ResourceNotFoundException("해당 이메일로 가입된 유저가 없습니다."));
        // 6자리 랜덤 숫자 코드를 생성합니다.
        String code = generateSixDigitCode();
        // 만료 시간을 계산합니다.
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(expirationTimeMinutes);

        // EmailVerification 엔티티를 생성하고 DB에 저장합니다.
        EmailVerification verification = EmailVerification.builder()
                .email(email)
                .code(code)
                .expiresAt(expiresAt)
                .build();
        emailVerificationRepository.save(verification);

        String subject = "Bookae 이메일 인증 코드"; // 이메일 제목
        String body = "<h1>Bookae</h1>"
                + "<p>이메일 인증을 완료하려면 아래 인증 코드를 입력해주세요.</p>"
                + "<h2>" + code + "</h2>"; // 이메일 본문 (HTML 형식)

        try {
            // MimeMessage 객체를 생성하여 이메일을 구성합니다.
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            // MimeMessageHelper를 사용하여 이메일 내용을 쉽게 설정합니다.
            MimeMessageHelper mimeMessageHelper = new MimeMessageHelper(mimeMessage, false, "UTF-8");
            mimeMessageHelper.setTo(email); // 수신자 이메일 주소
            mimeMessageHelper.setFrom(senderEmail); // 발신자 이메일 주소
            mimeMessageHelper.setSubject(subject); // 이메일 제목
            mimeMessageHelper.setText(body, true); // 이메일 본문 (true: HTML 형식으로 해석)

            // 이메일을 발송합니다.
            mailSender.send(mimeMessage);
            log.info("인증 이메일 발송 성공: {}", email);

        } catch (MessagingException e) {
            // 이메일 발송 중 예외 발생 시 로그를 기록합니다.
            log.error("인증 이메일 발송 실패: {}", email, e);
            // TODO: 이메일 발송 실패에 대한 예외 처리를 구현해야 합니다.
            throw new EmailSendingException("이메일 발송에 실패했습니다.", e);
        }
    }

    /**
     * 이메일과 인증 코드를 사용하여 이메일 인증을 완료합니다.
     * @param email 인증할 이메일
     * @param code 사용자가 입력한 인증 코드
     */
    @Transactional
    public void verifyEmail(String email, String code) {
        // DB에서 해당 이메일로 발송된 가장 최신의 인증 정보를 조회합니다.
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
     * @return 6자리 숫자 문자열
     */
    private String generateSixDigitCode() {
        try {
            // 암호학적으로 안전한 난수 생성기를 사용합니다.
            SecureRandom random = SecureRandom.getInstanceStrong();
            // 100000부터 999999 사이의 난수를 생성합니다.
            int number = random.nextInt(900000) + 100000;
            return String.valueOf(number);
        } catch (NoSuchAlgorithmException e) {
            // SecureRandom.getInstanceStrong()이 실패할 경우 대체 로직
            log.warn("SecureRandom.getInstanceStrong() 실패. Math.random()으로 대체합니다.");
            int number = (int) (Math.random() * 900000) + 100000;
            return String.valueOf(number);
        }
    }

    /**
     * 매시간 만료된 인증 코드를 삭제하는 스케줄링 작업.
     */
    @Scheduled(cron = "0 0 * * * *") // 매시간 정각에 실행
    @Transactional
    public void cleanupExpiredVerificationCodes() {
        LocalDateTime now = LocalDateTime.now();
        log.info("만료된 이메일 인증 코드 삭제 작업을 시작합니다. 기준 시간: {}", now);
        emailVerificationRepository.deleteByExpiresAtBefore(now);
        log.info("만료된 이메일 인증 코드 삭제 작업을 완료했습니다.");
    }
}
