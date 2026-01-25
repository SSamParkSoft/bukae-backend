package com.java.bukae.user.entity.credit;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum CreditStatus {
    SUCCESS("성공"),
    FAILED("실패"),
    CANCELLED("취소(롤백)");

    private final String description;
}
