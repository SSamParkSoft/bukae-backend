package com.java.bukae.email.exception;

/**
 * 인증 코드가 일치하지 않거나, 인증 내역을 찾을 수 없을 때 던지는 예외
 */
public class InvalidVerificationCodeException extends RuntimeException {
    public InvalidVerificationCodeException(String message) {
        super(message);
    }
}