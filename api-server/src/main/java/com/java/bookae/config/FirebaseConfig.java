package com.java.bookae.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "firebase")
public record FirebaseConfig(
    String apiKey,
    String authDomain,
    String projectId,
    String storageBucket,
    String messagingSenderId,
    String appId,
    String measurementId
) {}
