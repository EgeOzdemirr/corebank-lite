package io.github.egeozdemirr.corebank.aml.domain.risk;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import java.time.Instant;
import java.util.Objects;

/** An alert on one of a customer's accounts, as the risk score weighs it: its rule version's weight and its time. */
public record ScoredAlert(AlertId alertId, RuleReference rule, RuleWeight weight, Instant detectedAt) {

    public ScoredAlert {
        Objects.requireNonNull(alertId, "alertId");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(weight, "weight");
        Objects.requireNonNull(detectedAt, "detectedAt");
    }
}
