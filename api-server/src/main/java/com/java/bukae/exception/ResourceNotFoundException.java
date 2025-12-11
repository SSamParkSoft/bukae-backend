package com.java.bukae.exception;

// @ResponseStatus 제거 (핸들러가 처리함)
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}