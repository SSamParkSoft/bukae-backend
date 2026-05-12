package com.java.bukae.user.dto.auth;

public record TokenReissueResult(
        String accessToken,
        long accessExpiresIn,
        String refreshToken,
        long refreshExpiresIn,
        String tokenType
) {
    public static TokenReissueResult of(
            String accessToken,
            long accessExpiresIn,
            String refreshToken,
            long refreshExpiresIn
    ) {
        return new TokenReissueResult(
                accessToken,
                accessExpiresIn,
                refreshToken,
                refreshExpiresIn,
                "Bearer"
        );
    }

    public TokenResponse toTokenResponse() {
        return TokenResponse.of(accessToken, accessExpiresIn);
    }
}
