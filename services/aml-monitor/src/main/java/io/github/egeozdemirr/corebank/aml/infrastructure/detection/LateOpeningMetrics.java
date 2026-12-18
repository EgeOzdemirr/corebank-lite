package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.LateOpening;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * How often an account's opening reaches detection after its transfers, and how many alerts only the evaluation that
 * follows raised (ADR-0028): {@code aml_late_opening_reevaluations_total} and
 * {@code aml_late_opening_alerts_total{rule}}. They show how often the race between account-service's and
 * transfer-service's events happens; every series exists from the start, at zero.
 */
final class LateOpeningMetrics {

    static final String REEVALUATIONS = "aml.late.opening.reevaluations";
    static final String ALERTS = "aml.late.opening.alerts";
    static final String RULE_TAG = "rule";

    private final Counter reevaluations;
    private final Map<RuleId, Counter> alertsByRule;

    private LateOpeningMetrics(Counter reevaluations, Map<RuleId, Counter> alertsByRule) {
        this.reevaluations = reevaluations;
        this.alertsByRule = Map.copyOf(alertsByRule);
    }

    static LateOpeningMetrics register(MeterRegistry meters, Detector detector) {
        Objects.requireNonNull(meters, "meters");
        Counter reevaluations = Counter.builder(REEVALUATIONS)
                .description("Account openings that arrived after transfers of the account, which were evaluated again")
                .register(meters);
        Map<RuleId, Counter> alertsByRule = detector.rulesNeedingOpening().stream()
                .collect(Collectors.toMap(Function.identity(), rule -> Counter.builder(ALERTS)
                        .description("Alerts raised only by evaluating transfers again after a late account opening")
                        .tag(RULE_TAG, rule.toString())
                        .register(meters)));
        return new LateOpeningMetrics(reevaluations, alertsByRule);
    }

    void record(LateOpening lateOpening) {
        reevaluations.increment();
        for (Alert alert : lateOpening.alerts()) {
            Counter counter = alertsByRule.get(alert.rule().ruleId());
            if (counter == null) {
                throw new IllegalStateException("an alert after a late opening from a rule that does not need one: "
                        + alert.rule());
            }
            counter.increment();
        }
    }
}
