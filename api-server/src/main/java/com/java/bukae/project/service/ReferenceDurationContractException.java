package com.java.bukae.project.service;

public class ReferenceDurationContractException extends RuntimeException {

    public static final String PUBLIC_CODE = "REFERENCE_DURATION_CONTRACT_INVALID";

    public ReferenceDurationContractException(String message) {
        super(message);
    }
}
