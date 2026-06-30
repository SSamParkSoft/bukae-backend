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
        String planName,
        long planTotal
) {
    public CreditProperties {
        if (initialGrant <= 0) {
            initialGrant = 10_000L;
        }
        if (oneMinuteAnalysisCost <= 0) {
            oneMinuteAnalysisCost = 120L;
        }
        if (oneMinuteGenerationCost <= 0) {
            oneMinuteGenerationCost = 160L;
        }
        if (twoMinuteAnalysisCost <= 0) {
            twoMinuteAnalysisCost = 150L;
        }
        if (twoMinuteGenerationCost <= 0) {
            twoMinuteGenerationCost = 180L;
        }
        if (threeMinuteAnalysisCost <= 0) {
            threeMinuteAnalysisCost = 200L;
        }
        if (threeMinuteGenerationCost <= 0) {
            threeMinuteGenerationCost = 240L;
        }
        if (planName == null || planName.isBlank()) {
            planName = "beta";
        }
        if (planTotal <= 0) {
            planTotal = initialGrant;
        }
    }
}
