package com.java.bukae.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.credit")
public record CreditProperties(
        long initialGrant,
        long oneMinuteAnalysisCost,
        long oneMinuteGenerationCost,
        long twoMinuteAnalysisCost,
        long twoMinuteGenerationCost,
        long threeMinuteAnalysisCost,
        long threeMinuteGenerationCost,
        String planName
) {
    public CreditProperties {
        if (initialGrant <= 0) {
            initialGrant = 3_000L;
        }
        if (oneMinuteAnalysisCost <= 0) {
            oneMinuteAnalysisCost = 300L;
        }
        if (oneMinuteGenerationCost <= 0) {
            oneMinuteGenerationCost = 400L;
        }
        if (twoMinuteAnalysisCost <= 0) {
            twoMinuteAnalysisCost = 350L;
        }
        if (twoMinuteGenerationCost <= 0) {
            twoMinuteGenerationCost = 500L;
        }
        if (threeMinuteAnalysisCost <= 0) {
            threeMinuteAnalysisCost = 400L;
        }
        if (threeMinuteGenerationCost <= 0) {
            threeMinuteGenerationCost = 600L;
        }
        if (planName == null || planName.isBlank()) {
            planName = "beta";
        }
    }
}
