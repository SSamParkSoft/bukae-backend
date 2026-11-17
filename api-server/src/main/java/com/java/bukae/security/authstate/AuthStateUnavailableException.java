package com.java.bukae.security.authstate;

/** Operational failure: callers must fail closed without treating it as an invalid JWT. */
public class AuthStateUnavailableException extends RuntimeException {
    public AuthStateUnavailableException(String message) {
        super(message);
    }

    public AuthStateUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
