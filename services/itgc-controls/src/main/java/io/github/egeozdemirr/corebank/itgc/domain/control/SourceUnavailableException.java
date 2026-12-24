package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/** The system a control tests could not be read; the run ends without a verdict. */
public final class SourceUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final UnavailableReason reason;

    public SourceUnavailableException(UnavailableReason reason, Throwable cause) {
        super("the control's source is unavailable: " + reason, cause);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    public SourceUnavailableException(UnavailableReason reason) {
        this(reason, null);
    }

    public UnavailableReason reason() {
        return reason;
    }
}
