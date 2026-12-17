package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersionConflictException;
import io.github.egeozdemirr.corebank.aml.domain.rule.RulesLock;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the configured rule versions in force at start-up. Each must match rules.lock and, once registered, keep the
 * parameters it was registered with; otherwise the service does not start (ADR-0028).
 */
@Service
public class RuleVersionService {

    private final RuleVersionStore store;
    private final Clock clock;

    public RuleVersionService(RuleVersionStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional
    public RuleSet register(RuleSet rules, RulesLock lock) {
        rules.definitions().forEach(lock::check);
        rules.definitions().forEach(this::register);
        return rules;
    }

    private void register(RuleDefinition definition) {
        store.addIfAbsent(RegisteredRuleVersion.of(definition, clock.instant()));
        RegisteredRuleVersion registered = store.find(definition.reference())
                .orElseThrow(() -> new IllegalStateException(definition.reference() + " was not registered"));
        if (!registered.digest().equals(definition.digest())) {
            throw RuleVersionConflictException.changedSinceRegistered(definition);
        }
    }
}
