package com.java.bukae.email.exception;

/**
 * 이메일 인증 코드가 만료되었을 때 던지는 예외
 */
public class ExpiredVerificationCodeException extends RuntimeException {
    public ExpiredVerificationCodeException(String message) {
        super(message);
    }
}