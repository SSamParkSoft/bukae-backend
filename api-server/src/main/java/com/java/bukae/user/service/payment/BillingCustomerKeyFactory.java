package com.java.bukae.user.service.payment;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Component
public final class BillingCustomerKeyFactory {

    private static final String PREFIX = "bukae_c_";

    public String forUser(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("user id must not be null");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(("bukae-customer:" + userId)
                    .getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(hash, 0, 24);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("customer key hashing is unavailable");
        }
    }
}
