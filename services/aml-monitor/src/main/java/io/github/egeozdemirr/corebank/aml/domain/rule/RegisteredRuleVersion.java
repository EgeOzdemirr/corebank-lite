package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Instant;
import java.util.Objects;

/** A rule version as the rule_version table keeps it: alerts refer to it (ADR-0028). */
public record RegisteredRuleVersion(
        RuleReference reference, RuleWeight weight, String parameters, ParameterDigest digest, Instant registeredAt) {

    public RegisteredRuleVersion {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(weight, "weight");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(registeredAt, "registeredAt");
    }

    public static RegisteredRuleVersion of(RuleDefinition definition, Instant registeredAt) {
        return new RegisteredRuleVersion(definition.reference(), definition.weight(), definition.canonicalText(),
                definition.digest(), registeredAt);
    }
}
