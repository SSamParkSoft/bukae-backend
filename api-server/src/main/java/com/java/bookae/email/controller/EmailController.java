package com.java.bookae.email.controller;

import com.java.bookae.email.dto.EmailVerificationRequest;
import com.java.bookae.email.dto.EmailVerifyRequest;
import com.java.bookae.email.service.EmailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 이메일 인증 관련 API 엔드포인트를 제공하는 컨트롤러입니다.
 */
@Tag(name = "Email API", description = "이메일 인증을 위한 API")
@RestController
@RequestMapping("/api/email")
@RequiredArgsConstructor
public class EmailController {

    private final EmailService emailService;

    /**
     * 인증 코드 이메일을 발송합니다.
     * @param request 이메일 주소를 포함하는 요청 DTO
     * @return 성공 메시지를 포함하는 ResponseEntity
     */
    @Operation(summary = "인증코드 이메일 발송", description = "지정된 이메일 주소로 6자리 인증 코드를 발송합니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "이메일 발송 성공"),
            @ApiResponse(responseCode = "400", description = "잘못된 이메일 형식 또는 요청", content = @Content(schema = @Schema(implementation = Error.class))),
            @ApiResponse(responseCode = "429", description = "너무 잦은 요청 (IP 기준 1분에 1회)", content = @Content(schema = @Schema(implementation = Error.class))),
            @ApiResponse(responseCode = "500", description = "이메일 발송 실패", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @PostMapping("/send-verification")
    public ResponseEntity<?> sendVerificationEmail(@Valid @RequestBody EmailVerificationRequest request) {
        emailService.sendVerificationEmail(request.getEmail());
        return ResponseEntity.ok("인증 코드가 포함된 이메일이 발송되었습니다. 5분 안에 확인해주세요.");
    }

    /**
     * 이메일과 인증 코드를 사용하여 인증을 확인합니다.
     * @param request 이메일과 인증 코드를 포함하는 요청 DTO
     * @return 성공 또는 실패 메시지를 포함하는 ResponseEntity
     */
    @Operation(summary = "이메일 인증코드 확인", description = "이메일과 인증 코드를 사용하여 인증을 완료합니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "이메일 인증 성공"),
            @ApiResponse(responseCode = "400", description = "인증 코드가 유효하지 않거나 만료됨", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @PostMapping("/verify")
    public ResponseEntity<?> verifyEmail(@Valid @RequestBody EmailVerifyRequest request) {
        emailService.verifyEmail(request.getEmail(), request.getCode());
        return ResponseEntity.ok("이메일 인증이 성공적으로 완료되었습니다.");
    }
}
