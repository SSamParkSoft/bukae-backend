package com.java.bukae.user.service.payment;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.config.TossPaymentsProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public final class BillingKeyCipher {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKeySpec key;
    private final int keyVersion;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public BillingKeyCipher(TossPaymentsProperties properties, BillingProperties billingProperties) {
        if (billingProperties.tossAdapterSelected()) {
            this.key = new SecretKeySpec(decodeKey(properties.encryptionKey()), "AES");
            this.keyVersion = requireVersion(properties.encryptionKeyVersion());
        } else {
            this.key = null;
            this.keyVersion = properties.encryptionKeyVersion();
        }
    }

    BillingKeyCipher(String base64Key, int keyVersion) {
        this.key = new SecretKeySpec(decodeKey(base64Key), "AES");
        this.keyVersion = requireVersion(keyVersion);
    }

    public String encrypt(String plaintext) {
        requireText(plaintext, "billing key");
        requireConfigured();
        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(ciphertext, 0, payload, iv.length, ciphertext.length);
            return versionPrefix() + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("billing key encryption failed");
        }
    }

    public String decrypt(String versionedCiphertext) {
        requireConfigured();
        requireText(versionedCiphertext, "billing key ciphertext");
        String prefix = versionPrefix();
        if (!versionedCiphertext.startsWith(prefix)) {
            throw invalidCiphertext();
        }
        byte[] payload;
        try {
            payload = Base64.getDecoder().decode(versionedCiphertext.substring(prefix.length()));
        } catch (IllegalArgumentException exception) {
            throw invalidCiphertext();
        }
        if (payload.length <= IV_LENGTH_BYTES) {
            throw invalidCiphertext();
        }

        byte[] iv = new byte[IV_LENGTH_BYTES];
        byte[] ciphertext = new byte[payload.length - IV_LENGTH_BYTES];
        System.arraycopy(payload, 0, iv, 0, iv.length);
        System.arraycopy(payload, iv.length, ciphertext, 0, ciphertext.length);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | RuntimeException exception) {
            throw invalidCiphertext();
        }
    }

    private void requireConfigured() {
        if (key == null) {
            throw new IllegalStateException("billing key cipher is not configured");
        }
    }

    private String versionPrefix() {
        return "v" + keyVersion + ":";
    }

    private static byte[] decodeKey(String encoded) {
        requireText(encoded, "encryption key");
        final byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("encryption key must be valid Base64");
        }
        if (decoded.length != 32) {
            throw new IllegalArgumentException("encryption key must decode to exactly 32 bytes");
        }
        return decoded;
    }

    private static int requireVersion(int version) {
        if (version <= 0) {
            throw new IllegalArgumentException("encryption key version must be positive");
        }
        return version;
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    private static IllegalArgumentException invalidCiphertext() {
        return new IllegalArgumentException("billing key ciphertext is invalid");
    }
}
