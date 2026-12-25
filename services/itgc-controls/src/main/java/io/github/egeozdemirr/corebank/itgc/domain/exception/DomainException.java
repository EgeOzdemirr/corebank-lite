package io.github.egeozdemirr.corebank.itgc.domain.exception;

/** A request the domain refuses, with its category and a code that callers can rely on. */
public abstract class DomainException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ErrorCategory category;
    private final String errorCode;

    protected DomainException(ErrorCategory category, String errorCode, String message) {
        super(message);
        this.category = category;
        this.errorCode = errorCode;
    }

    public ErrorCategory category() {
        return category;
    }

    public String errorCode() {
        return errorCode;
    }
}
