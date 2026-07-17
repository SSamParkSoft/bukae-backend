package com.java.bukae.user.service.account;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@ConfigurationProperties(prefix = "app.account-withdrawal")
public class AccountWithdrawalFeatureGate {
    private boolean enabled;
    private String canaryUserIds = "";
    private Set<UUID> parsedCanaryUserIds = Set.of();

    public AccountWithdrawalFeatureGate() {
    }

    public AccountWithdrawalFeatureGate(boolean enabled, String canaryUserIds) {
        this.enabled = enabled;
        setCanaryUserIds(canaryUserIds);
    }

    public boolean allows(UUID userId) {
        return userId != null && enabled
                && (parsedCanaryUserIds.isEmpty() || parsedCanaryUserIds.contains(userId));
    }

    public boolean isAllowed(UUID userId) {
        return allows(userId);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getCanaryUserIds() {
        return canaryUserIds;
    }

    public void setCanaryUserIds(String canaryUserIds) {
        this.canaryUserIds = canaryUserIds == null ? "" : canaryUserIds;
        this.parsedCanaryUserIds = Arrays.stream(this.canaryUserIds.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(UUID::fromString)
                .collect(Collectors.toUnmodifiableSet());
    }
}
