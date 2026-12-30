package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * How many new alerts reached the analysts, by rule ({@code aml_alerts_stored_total{rule}}); an alert raised twice
 * counts once. Every rule in force is there at zero from the start, so that no alert differs from no such rule
 * (ADR-0018).
 */
@Component
class StoredAlertMetrics {

    static final String STORED_METER = "aml.alerts.stored";
    static final String RULE_TAG = "rule";

    private final MeterRegistry meters;

    StoredAlertMetrics(RuleSet rulesInForce, MeterRegistry meters) {
        this.meters = meters;
        rulesInForce.definitions().forEach(rule -> counter(rule.ruleId()));
    }

    void stored(RuleId rule) {
        counter(rule).increment();
    }

    /** The registry keeps one counter per rule. An alert may still come of a rule that is no longer in force. */
    private Counter counter(RuleId rule) {
        return Counter.builder(STORED_METER).description("New alerts stored for the analysts")
                .tag(RULE_TAG, rule.value())
                .register(meters);
    }
}
