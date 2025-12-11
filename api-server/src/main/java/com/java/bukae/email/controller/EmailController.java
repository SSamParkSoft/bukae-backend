package com.java.bukae.email.controller;

import com.java.bukae.email.dto.EmailResponse;
import com.java.bukae.email.dto.EmailVerificationRequest;
import com.java.bukae.email.dto.EmailVerifyRequest;
import com.java.bukae.email.service.EmailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Email API", description = "이메일 인증 관련 API")
@RestController
@RequestMapping("/api/email")
@RequiredArgsConstructor
public class EmailController {

    private final EmailService emailService;

    @Operation(summary = "회원가입 인증 메일 발송", description = "회원가입을 위해 이메일 중복 확인 후 인증 코드를 발송합니다.")
    @PostMapping("/verification/join")
    public ResponseEntity<EmailResponse> sendJoinVerification(@Valid @RequestBody EmailVerificationRequest request) {
        emailService.sendJoinVerification(request.email());
        
        return ResponseEntity.ok(EmailResponse.of("회원가입 인증 코드가 발송되었습니다. 5분 내 확인해주세요."));
    }

    @Operation(summary = "비밀번호 재설정 인증 메일 발송", description = "가입된 유저인지 확인 후 비밀번호 재설정용 인증 코드를 발송합니다.")
    @PostMapping("/verification/password")
    public ResponseEntity<EmailResponse> sendPasswordResetVerification(@Valid @RequestBody EmailVerificationRequest request) {
        emailService.sendPasswordResetVerification(request.email());
        
        return ResponseEntity.ok(EmailResponse.of("비밀번호 재설정 인증 코드가 발송되었습니다. 5분 내 확인해주세요."));
    }

    @Operation(summary = "이메일 인증코드 확인", description = "이메일과 전송된 인증 코드를 일치하는지 확인합니다.")
    @PostMapping("/verify")
    public ResponseEntity<EmailResponse> verifyEmail(@Valid @RequestBody EmailVerifyRequest request) {
        emailService.verifyEmail(request.email(), request.code());
        
        return ResponseEntity.ok(EmailResponse.of("이메일 인증이 성공적으로 완료되었습니다."));
    }
}