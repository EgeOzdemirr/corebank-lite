package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.util.Optional;

/** The rule versions the service has run with, append-only (ADR-0028). */
public interface RuleVersionStore {

    /** Adds the version unless it is there already; an existing one is never changed. */
    void addIfAbsent(RegisteredRuleVersion version);

    Optional<RegisteredRuleVersion> find(RuleReference reference);
}
