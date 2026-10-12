package com.java.bukae.project.persistence;

/** Temporary local capacity exhaustion; never a domain-terminal failure. */
public class DbWriteBusyException extends RuntimeException {
    public DbWriteBusyException() { super("Database write capacity is temporarily busy"); }
    public DbWriteBusyException(InterruptedException cause) { super("Database write admission interrupted", cause); }
}
