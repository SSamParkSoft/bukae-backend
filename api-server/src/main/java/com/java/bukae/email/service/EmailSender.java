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
     * * @param to 수신자 이메일
     * @param subject 이메일 제목 (수정됨: 파라미터로 받도록 변경)
     * @param code 인증 코드
     */
    @Async
    public void sendEmailAsync(String to, String subject, String code) {
        String body = createEmailBody(code);

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, "UTF-8");
            
            helper.setTo(to);
            helper.setFrom(senderEmail);
            helper.setSubject(subject); // 전달받은 제목 사용
            helper.setText(body, true);

            mailSender.send(mimeMessage);
            log.info("📧 인증 이메일 발송 성공: {} (제목: {})", to, subject);
            
        } catch (MessagingException e) {
            log.error("❌ 인증 이메일 발송 실패: {}", to, e);
        }
    }

    private String createEmailBody(String code) {
        return "<div style='text-align:center; padding: 20px; border: 1px solid #ddd;'>"
                + "<h1>Bukae 본인 인증</h1>"
                + "<p>아래 인증 코드를 입력하여 인증을 완료해주세요.</p>"
                + "<h2 style='color: blue; letter-spacing: 5px;'>" + code + "</h2>"
                + "</div>";
    }
}