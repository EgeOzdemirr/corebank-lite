package io.github.egeozdemirr.corebank.audit.application;

/** The identity provider gave no usable answer; the next run asks again from the same place. */
public class IdentityEventsUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Without a cause on purpose: the scheduler logs the whole exception, and the message of a cause can quote the
     * identity provider's answer, which holds names and addresses.
     *
     * @param errorType the kind of failure, such as a class name
     */
    public IdentityEventsUnavailableException(String errorType) {
        super(errorType);
    }
}
