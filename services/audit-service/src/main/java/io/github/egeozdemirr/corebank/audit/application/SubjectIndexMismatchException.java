package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerification;

/** A new generation of the subject index does not say what the chain says, so it must not answer searches. */
public class SubjectIndexMismatchException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    SubjectIndexMismatchException(SubjectIndexVerification verification) {
        super("The new subject index does not match the chain it was built from: " + verification);
    }
}
