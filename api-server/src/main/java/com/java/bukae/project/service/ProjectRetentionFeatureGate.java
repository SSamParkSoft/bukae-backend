package com.java.bukae.project.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ProjectRetentionFeatureGate {

    private final boolean enforcementEnabled;

    public ProjectRetentionFeatureGate(
            @Value("${app.project-retention.enforcement-enabled:false}") boolean enforcementEnabled
    ) {
        this.enforcementEnabled = enforcementEnabled;
    }

    public boolean enforcementEnabled() {
        return enforcementEnabled;
    }
}
