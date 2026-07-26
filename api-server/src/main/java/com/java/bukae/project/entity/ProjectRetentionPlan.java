package com.java.bukae.project.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ProjectRetentionPlan {
    BETA(30),
    PRO(60);

    private final int retentionDays;
}
