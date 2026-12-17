package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.Objects;

/** One version of one rule, the unit that rules.lock pins and that an alert names (ADR-0028). */
public record RuleReference(RuleId ruleId, RuleVersion version) {

    public RuleReference {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(version, "version");
    }

    @Override
    public String toString() {
        return ruleId + " v" + version;
    }
}
