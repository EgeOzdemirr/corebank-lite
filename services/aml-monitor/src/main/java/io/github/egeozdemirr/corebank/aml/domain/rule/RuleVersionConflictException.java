package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.io.Serial;

/**
 * A rule version whose parameters are not the ones it was fixed with. The service does not start with one: alerts
 * name a rule version, and it must mean the same parameters for every alert (ADR-0028).
 */
public final class RuleVersionConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private RuleVersionConflictException(String message) {
        super(message);
    }

    static RuleVersionConflictException notLocked(RuleDefinition definition) {
        return new RuleVersionConflictException(definition.reference() + " is not in rules.lock; add the line \""
                + lockLine(definition) + "\"");
    }

    static RuleVersionConflictException changedSinceLocked(RuleDefinition definition) {
        return new RuleVersionConflictException(definition.reference() + "'s parameters differ from rules.lock; "
                + "a changed parameter or weight needs a new version of " + definition.ruleId()
                + " and its own line in rules.lock");
    }

    public static RuleVersionConflictException changedSinceRegistered(RuleDefinition definition) {
        return new RuleVersionConflictException(definition.reference()
                + " was registered with other parameters; a changed parameter or weight needs a new version");
    }

    private static String lockLine(RuleDefinition definition) {
        return definition.ruleId() + " " + definition.version() + " " + definition.digest();
    }
}
