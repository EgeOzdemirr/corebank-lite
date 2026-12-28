package io.github.egeozdemirr.corebank.audit.application;

/**
 * There is no index by subject with the service's key and rules yet (ADR-0039). An empty list instead would say that
 * nothing is on record about the subject.
 */
public class SubjectIndexNotBuiltException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SubjectIndexNotBuiltException() {
        super("The index by subject is being built");
    }
}
