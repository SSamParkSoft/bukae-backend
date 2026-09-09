package com.java.bukae.user.service.credit;

import com.java.bukae.user.config.CreditProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CreditCostPolicy {

    private final CreditProperties properties;

    public CreditTier tierForDurationSec(Double durationSec) {
        if (durationSec != null && durationSec > 0 && durationSec <= CreditTier.ONE_MINUTE.maxDurationSec()) {
            return CreditTier.ONE_MINUTE;
        }
        if (durationSec != null && durationSec > CreditTier.ONE_MINUTE.maxDurationSec()
                && durationSec <= CreditTier.TWO_MINUTE.maxDurationSec()) {
            return CreditTier.TWO_MINUTE;
        }
        return CreditTier.THREE_MINUTE;
    }

    public long analysisCost(CreditTier tier) {
        return switch (tier) {
            case ONE_MINUTE -> properties.oneMinuteAnalysisCost();
            case TWO_MINUTE -> properties.twoMinuteAnalysisCost();
            case THREE_MINUTE -> properties.threeMinuteAnalysisCost();
        };
    }

    public long referenceAnalysisCost(CreditTier tier) {
        return switch (tier) {
            case ONE_MINUTE -> properties.referenceOneMinuteAnalysisCost();
            case TWO_MINUTE -> properties.referenceTwoMinuteAnalysisCost();
            case THREE_MINUTE -> properties.referenceThreeMinuteAnalysisCost();
        };
    }

    public long generationCost(CreditTier tier) {
        return switch (tier) {
            case ONE_MINUTE -> properties.oneMinuteGenerationCost();
            case TWO_MINUTE -> properties.twoMinuteGenerationCost();
            case THREE_MINUTE -> properties.threeMinuteGenerationCost();
        };
    }

    public long maxAnalysisCost() {
        return analysisCost(CreditTier.THREE_MINUTE);
    }

    public long maxReferenceAnalysisCost() {
        return referenceAnalysisCost(CreditTier.THREE_MINUTE);
    }

    public long referencePromptUnlockCost() {
        return properties.referencePromptUnlockCost();
    }

    public long referenceReportUnlockCost() {
        return properties.referenceReportUnlockCost();
    }

    public long referenceIdeationCost() {
        return properties.referenceIdeationCost();
    }
}
