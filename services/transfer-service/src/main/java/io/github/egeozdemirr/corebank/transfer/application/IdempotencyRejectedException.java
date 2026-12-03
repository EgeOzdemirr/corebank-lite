package io.github.egeozdemirr.corebank.transfer.application;

import java.io.Serial;

/** A write request refused by the idempotency check before anything was processed (ADR-0006). */
public final class IdempotencyRejectedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Reason reason;

    public IdempotencyRejectedException(Reason reason) {
        super(reason.description);
        this.reason = reason;
    }

    public IdempotencyRejectedException(Reason reason, Throwable cause) {
        super(reason.description, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    /** Each reason has a stable error code; the API maps reasons to HTTP statuses. */
    public enum Reason {
        KEY_REQUIRED("IDEMPOTENCY_KEY_REQUIRED", "Write requests need an Idempotency-Key header."),
        KEY_INVALID("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must be 1 to 64 letters, digits, '-' or '_'."),
        KEY_REUSED("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request."),
        REQUEST_IN_PROGRESS("IDEMPOTENCY_REQUEST_IN_PROGRESS",
                "A request with this Idempotency-Key is still being processed; retry shortly."),
        STORE_UNAVAILABLE("IDEMPOTENCY_STORE_UNAVAILABLE",
                "Idempotency cannot be guaranteed right now; nothing was processed, try again.");

        private final String errorCode;
        private final String description;

        Reason(String errorCode, String description) {
            this.errorCode = errorCode;
            this.description = description;
        }

        public String errorCode() {
            return errorCode;
        }
    }
}
