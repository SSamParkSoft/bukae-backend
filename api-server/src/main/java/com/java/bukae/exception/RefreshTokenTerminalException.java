package com.java.bukae.exception;

/**
 * Refresh-token terminal failures whose security revocation must commit.
 */
public class RefreshTokenTerminalException extends BusinessException {

    public RefreshTokenTerminalException(ErrorCode errorCode) {
        super(errorCode);
    }
}
