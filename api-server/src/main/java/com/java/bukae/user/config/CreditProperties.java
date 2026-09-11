package com.java.bukae.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.credit")
public record CreditProperties(
        long initialGrant,
        long oneMinuteAnalysisCost,
        long oneMinuteGenerationCost,
        long twoMinuteAnalysisCost,
        long twoMinuteGenerationCost,
        long threeMinuteAnalysisCost,
        long threeMinuteGenerationCost,
        long referenceOneMinuteAnalysisCost,
        long referenceTwoMinuteAnalysisCost,
        long referenceThreeMinuteAnalysisCost,
        long referencePromptUnlockCost,
        long referenceReportUnlockCost,
        @DefaultValue("200") long referenceIdeationCost
) {
    public CreditProperties(
            long initialGrant,
            long oneMinuteAnalysisCost,
            long oneMinuteGenerationCost,
            long twoMinuteAnalysisCost,
            long twoMinuteGenerationCost,
            long threeMinuteAnalysisCost,
            long threeMinuteGenerationCost
    ) {
        this(initialGrant, oneMinuteAnalysisCost, oneMinuteGenerationCost,
                twoMinuteAnalysisCost, twoMinuteGenerationCost,
                threeMinuteAnalysisCost, threeMinuteGenerationCost,
                200L, 250L, 300L, 200L, 100L, 200L);
    }

    @ConstructorBinding
    public CreditProperties {
        if (initialGrant <= 0) {
            initialGrant = 1_000L;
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
        if (referenceOneMinuteAnalysisCost <= 0) {
            referenceOneMinuteAnalysisCost = 200L;
        }
        if (referenceTwoMinuteAnalysisCost <= 0) {
            referenceTwoMinuteAnalysisCost = 250L;
        }
        if (referenceThreeMinuteAnalysisCost <= 0) {
            referenceThreeMinuteAnalysisCost = 300L;
        }
        if (referencePromptUnlockCost <= 0) {
            referencePromptUnlockCost = 200L;
        }
        if (referenceReportUnlockCost <= 0) {
            referenceReportUnlockCost = 100L;
        }
        if (referenceIdeationCost <= 0 || referenceIdeationCost > 1_000_000L) {
            throw new IllegalArgumentException("referenceIdeationCost must be between 1 and 1000000");
        }
    }
}
