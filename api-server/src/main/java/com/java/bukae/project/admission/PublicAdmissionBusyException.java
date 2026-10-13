package com.java.bukae.project.admission;

/** No admission result is implied; clients may safely retry with the original key. */
public class PublicAdmissionBusyException extends RuntimeException {
    public PublicAdmissionBusyException() {
        super("Admission is busy; retry with the same idempotency key");
    }
}
