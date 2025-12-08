package com.java.bukae.email.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class EmailSender {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String senderEmail;

    /**
     * 비동기(@Async)로 이메일을 발송합니다.
     * 이 메서드는 별도의 스레드에서 실행되므로 메인 트랜잭션을 점유하지 않습니다.
     */
    @Async
    public void sendEmailAsync(String to, String code) {
        String subject = "Bukae 이메일 인증 코드";
        String body = createEmailBody(code);

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, "UTF-8");
            helper.setTo(to);
            helper.setFrom(senderEmail);
            helper.setSubject(subject);
            helper.setText(body, true);

            mailSender.send(mimeMessage);
            log.info("비동기 인증 이메일 발송 성공: {}", to);
        } catch (MessagingException e) {
            log.error("비동기 인증 이메일 발송 실패: {}", to, e);
            // 비동기 메서드 내부의 예외는 Controller 까지 전파되지 않음.
            // 필요 시 운영팀 알림(Slack 등) 발송 로직 추가
        }
    }

    private String createEmailBody(String code) {
        return "<h1>Bukae</h1>"
                + "<p>이메일 인증을 완료하려면 아래 인증 코드를 입력해주세요.</p>"
                + "<h2>" + code + "</h2>";
    }
}
