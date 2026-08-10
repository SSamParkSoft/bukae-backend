package com.java.bukae.project.workflow.reference;

/** Sanitized dispatch failure classification persisted through the existing last_error column. */
public class ReferenceDispatchFailure extends RuntimeException {

    public enum Code {
        TEMPORAL_FRONTEND_UNAVAILABLE_PRE_ACCEPT,
        UNKNOWN_START_RESULT
    }

    private final Code code;

    private ReferenceDispatchFailure(Code code, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
    }

    public static ReferenceDispatchFailure preAccept(Throwable cause) {
        return new ReferenceDispatchFailure(Code.TEMPORAL_FRONTEND_UNAVAILABLE_PRE_ACCEPT, cause);
    }

    public static ReferenceDispatchFailure unknownStartResult(Throwable cause) {
        return new ReferenceDispatchFailure(Code.UNKNOWN_START_RESULT, cause);
    }

    public Code code() {
        return code;
    }
}
