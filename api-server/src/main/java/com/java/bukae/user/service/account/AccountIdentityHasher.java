package com.java.bukae.user.service.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;

@Component
public class AccountIdentityHasher {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final byte[] pepperBytes;

    public AccountIdentityHasher(@Value("${app.security.account-identity-pepper}") String pepper) {
        if (pepper == null || pepper.isBlank()) {
            throw new IllegalArgumentException("account identity pepper must not be blank");
        }
        this.pepperBytes = pepper.getBytes(StandardCharsets.UTF_8);
    }

    public String hash(String provider, String providerSubject) {
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("provider must not be blank");
        }
        if (providerSubject == null || providerSubject.isBlank()) {
            throw new IllegalArgumentException("provider subject must not be blank");
        }

        String canonical = provider.trim().toLowerCase(Locale.ROOT) + "\n" + providerSubject.trim();
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(pepperBytes, HMAC_ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("failed to hash account identity", e);
        }
    }
}
