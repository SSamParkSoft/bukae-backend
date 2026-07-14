package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.credit.CreditQuoteResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CreditQuoteService {

    private final CreditCostPolicy creditCostPolicy;

    public CreditQuoteResponse quote(CreditOperation operation, Double durationSec) {
        if (operation == CreditOperation.ANALYSIS && durationSec == null) {
            CreditTier tier = CreditTier.THREE_MINUTE;
            return new CreditQuoteResponse(
                    operation,
                    null,
                    tier,
                    creditCostPolicy.analysisCost(tier));
        }

        validate(operation, durationSec);

        CreditTier tier = creditCostPolicy.tierForDurationSec(durationSec);
        long requiredCredits = switch (operation) {
            case ANALYSIS -> creditCostPolicy.analysisCost(tier);
            case GENERATION -> creditCostPolicy.generationCost(tier);
        };

        return new CreditQuoteResponse(operation, durationSec, tier, requiredCredits);
    }

    private void validate(CreditOperation operation, Double durationSec) {
        if (operation == null
                || durationSec == null
                || !Double.isFinite(durationSec)
                || durationSec <= 0
                || durationSec > CreditTier.THREE_MINUTE.maxDurationSec()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }
}
