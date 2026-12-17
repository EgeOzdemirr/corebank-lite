package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.Map;
import java.util.Objects;

/**
 * rules.lock: the digest of every rule version there has been. A version's parameters are fixed once it is locked;
 * a changed parameter needs a new version and a new line (ADR-0028).
 */
public record RulesLock(Map<RuleReference, ParameterDigest> digests) {

    public RulesLock {
        digests = Map.copyOf(Objects.requireNonNull(digests, "digests"));
    }

    /** Refuses a definition whose version is missing from the lock or whose parameters differ from the locked ones. */
    public void check(RuleDefinition definition) {
        ParameterDigest locked = digests.get(definition.reference());
        if (locked == null) {
            throw RuleVersionConflictException.notLocked(definition);
        }
        if (!locked.equals(definition.digest())) {
            throw RuleVersionConflictException.changedSinceLocked(definition);
        }
    }
}
