package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.RaisedAlert;
import io.github.egeozdemirr.corebank.generator.domain.Label;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * How one known blind spot fared (docs/aml-evaluation.md): suspicious behaviour its rule does not cover by design, and
 * whether another rule caught it anyway. Not part of any rule's precision and recall.
 *
 * @param rule the rule it gets past
 * @param instances how many instances the traffic held
 * @param alertedByItsRule instances an alert of that rule hit; none, while it stays a blind spot
 * @param alertedByAnotherRule instances an alert of another rule hit: the rules covering for each other
 * @param otherRules the rules whose alerts hit an instance
 */
record BlindSpotScore(SuspiciousPattern blindSpot, String rule, int instances, int alertedByItsRule,
                      int alertedByAnotherRule, SortedSet<String> otherRules) {

    BlindSpotScore {
        otherRules = new TreeSet<>(otherRules);
    }

    static BlindSpotScore of(SuspiciousPattern blindSpot, List<Label> labels, List<RaisedAlert> alerts) {
        List<Label> instances = labels.stream().filter(label -> label.pattern() == blindSpot).toList();
        String rule = blindSpot.ruleId();
        List<List<RaisedAlert>> hitting = instances.stream()
                .map(label -> alerts.stream().filter(alert -> RuleScore.hits(alert, label)).toList()).toList();
        return new BlindSpotScore(blindSpot, rule, instances.size(),
                count(hitting, alert -> alert.ruleId().equals(rule)),
                count(hitting, alert -> !alert.ruleId().equals(rule)),
                hitting.stream().flatMap(List::stream).map(RaisedAlert::ruleId)
                        .filter(alertRule -> !alertRule.equals(rule)).collect(Collectors.toCollection(TreeSet::new)));
    }

    @Override
    public SortedSet<String> otherRules() {
        return new TreeSet<>(otherRules);
    }

    /** Both results together, as if one run had held the traffic of both. */
    BlindSpotScore plus(BlindSpotScore other) {
        if (blindSpot != other.blindSpot) {
            throw new IllegalArgumentException("Scores of " + blindSpot + " and " + other.blindSpot
                    + " do not add up");
        }
        SortedSet<String> rules = new TreeSet<>(otherRules);
        rules.addAll(other.otherRules);
        return new BlindSpotScore(blindSpot, rule, instances + other.instances,
                alertedByItsRule + other.alertedByItsRule, alertedByAnotherRule + other.alertedByAnotherRule, rules);
    }

    private static int count(List<List<RaisedAlert>> hittingEachInstance,
                             Predicate<RaisedAlert> condition) {
        return Math.toIntExact(hittingEachInstance.stream()
                .filter(alertsOnInstance -> alertsOnInstance.stream().anyMatch(condition)).count());
    }
}
