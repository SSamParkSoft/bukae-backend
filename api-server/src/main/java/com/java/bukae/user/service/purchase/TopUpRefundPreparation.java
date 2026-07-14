package com.java.bukae.user.service.purchase;

import com.java.bukae.user.entity.credit.CreditEvent;

import java.util.UUID;

public record TopUpRefundPreparation(CreditEvent event, UUID attemptId, long priceKrw) {
}
