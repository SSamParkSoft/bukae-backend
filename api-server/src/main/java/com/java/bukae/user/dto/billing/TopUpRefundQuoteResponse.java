package com.java.bukae.user.dto.billing;

public record TopUpRefundQuoteResponse(boolean eligible, long amountKrw, String reason) {
}
