package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.io.Serial;

/**
 * An alert names a rule version this database does not have yet, as when an instance with a new version raised it
 * before this one started with it. Not invalid: the event is retried until the version is registered (ADR-0010).
 */
public final class RuleVersionNotRegisteredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public RuleVersionNotRegisteredException(RuleReference rule) {
        super(rule + " is not registered yet");
    }
}
