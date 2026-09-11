package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingProductCode;
import org.springframework.stereotype.Component;

import java.time.Period;

@Component
public class CreditPolicyCatalogV1 {

    private static final String VERSION = "v1";
    private static final Period PLAN_CREDIT_VALIDITY = Period.ofMonths(1);
    private static final Period TOP_UP_CREDIT_VALIDITY = Period.ofMonths(1);

    private static final BetaPlan BETA = new BetaPlan(3_000L);
    private static final ProMonthlyPlan PRO_MONTHLY = new ProMonthlyPlan(
            15_900L,
            7_000L,
            1,
            1,
            15_900L,
            PLAN_CREDIT_VALIDITY);
    private static final ProSixMonthPlan PRO_SIX_MONTH = new ProSixMonthPlan(
            59_400L,
            7_000L,
            6,
            6,
            9_900L,
            PLAN_CREDIT_VALIDITY);
    private static final TopUpProduct TOP_UP = new TopUpProduct(9_900L, 7_000L, TOP_UP_CREDIT_VALIDITY);

    public String version() {
        return VERSION;
    }

    public BetaPlan beta() {
        return BETA;
    }

    public ProMonthlyPlan proMonthly() {
        return PRO_MONTHLY;
    }

    public ProSixMonthPlan proSixMonth() {
        return PRO_SIX_MONTH;
    }

    public TopUpProduct topUp() {
        return TOP_UP;
    }

    public long priceKrw(BillingProductCode productCode) {
        return switch (productCode) {
            case PRO_MONTHLY -> 15_900L;
            case PRO_SIX_MONTH -> 59_400L;
            case TOP_UP_7000, SERVICE_PASS_7000 -> 9_900L;
        };
    }

    public long credits(BillingProductCode productCode) {
        return switch (productCode) {
            case PRO_MONTHLY, PRO_SIX_MONTH, TOP_UP_7000, SERVICE_PASS_7000 -> 7_000L;
        };
    }

    public record BetaPlan(long initialCredits) {
    }

    public record ProMonthlyPlan(
            long priceKrw,
            long monthlyCredits,
            int termMonths,
            int periodCount,
            long refundPerPeriodKrw,
            Period creditValidity
    ) {
    }

    public record ProSixMonthPlan(
            long priceKrw,
            long monthlyCredits,
            int termMonths,
            int periodCount,
            long refundPerPeriodKrw,
            Period creditValidity
    ) {
    }

    public record TopUpProduct(long priceKrw, long credits, Period creditValidity) {
    }
}
