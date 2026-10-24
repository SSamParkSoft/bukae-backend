package com.java.bukae.security.mcp;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 운영 secret에서 공급받는 AES-256 키로 OAuth credential을 저장한다. 키를 생성하지 않는다. */
public final class McpCredentialCipher {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public McpCredentialCipher(String base64Key) {
        byte[] bytes = Base64.getDecoder().decode(base64Key);
        if (bytes.length != 32)
            throw new IllegalArgumentException("MCP encryption key must be 256 bits");
        key = new SecretKeySpec(bytes, "AES");
    }

    public String encrypt(String value, String binding) {
        if (value == null) return null;
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, nonce, binding);
            return "v1:"
                    + Base64.getEncoder().encodeToString(nonce)
                    + ":"
                    + Base64.getEncoder()
                            .encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Cannot encrypt MCP credential", error);
        }
    }

    public String decrypt(String value, String binding) {
        if (value == null) return null;
        try {
            String[] parts = value.split(":", -1);
            if (parts.length != 3 || !parts[0].equals("v1"))
                throw new IllegalArgumentException("Invalid ciphertext");
            Cipher cipher =
                    cipher(Cipher.DECRYPT_MODE, Base64.getDecoder().decode(parts[1]), binding);
            return new String(
                    cipher.doFinal(Base64.getDecoder().decode(parts[2])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            // Do not include ciphertext/plaintext in error messages.
            throw new IllegalStateException("Cannot decrypt MCP credential");
        }
    }

    private Cipher cipher(int mode, byte[] nonce, String binding) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(binding.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
