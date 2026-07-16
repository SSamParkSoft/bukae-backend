package com.java.bukae.user.dto.billing;

import java.util.List;

public record BillingTransactionPageResponse(
        List<BillingTransactionSummaryResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasPrevious,
        boolean hasNext
) {
}
