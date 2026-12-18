package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.RaisedAlert;
import io.github.egeozdemirr.corebank.generator.domain.EventId;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Label;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * One rule's result on labelled traffic (docs/aml-evaluation.md). An alert hits a label when it is on the label's
 * account and shares a triggering event with it. Alerts that hit a known blind spot are left out: the activity is
 * suspicious, so such an alert is not a false positive, and it is not the rule's own pattern either (see
 * {@link BlindSpotScore}). A true positive hits a suspicious pattern of its rule; every other
 * alert is a false positive, whether it hit one of the rule's near misses, was triggered by an event of another
 * labelled pattern (an account on the other side of one), or neither. A suspicious pattern no alert of its rule hit is
 * missed.
 *
 * @param patterns suspicious patterns labelled for the rule
 * @param found those an alert of the rule hit
 * @param alerts alerts the rule raised, apart from those on blind spots
 * @param truePositives alerts that hit a suspicious pattern of the rule
 * @param onNearMisses false positives that hit one of the rule's near misses
 * @param besideOtherPatterns other false positives triggered by an event of another labelled pattern
 */
record RuleScore(String ruleId, int patterns, int found, int alerts, int truePositives, int onNearMisses,
                 int besideOtherPatterns) {

    private static final int SCALE = 3;

    static RuleScore of(String ruleId, List<Label> labels, List<RaisedAlert> alerts) {
        List<Label> patterns = labelsOf(ruleId, Expectation.SUSPICIOUS, labels);
        List<Label> nearMisses = labelsOf(ruleId, Expectation.NEAR_MISS, labels);
        List<Label> blindSpots = labels.stream().filter(label -> label.expectation() == Expectation.EXPECTED_MISS)
                .toList();
        List<RaisedAlert> raised = alerts.stream()
                .filter(alert -> alert.ruleId().equals(ruleId) && !hitsAny(alert, blindSpots)).toList();
        List<RaisedAlert> wrong = raised.stream().filter(alert -> !hitsAny(alert, patterns)).toList();
        List<RaisedAlert> notOnNearMisses = wrong.stream().filter(alert -> !hitsAny(alert, nearMisses)).toList();
        return new RuleScore(ruleId, patterns.size(),
                count(patterns, label -> raised.stream().anyMatch(alert -> hits(alert, label))),
                raised.size(), raised.size() - wrong.size(), wrong.size() - notOnNearMisses.size(),
                count(notOnNearMisses, alert -> labels.stream().anyMatch(label -> sharesAnEvent(alert, label))));
    }

    /** Both results together, as if one run had held the traffic of both: precision and recall over all of it. */
    RuleScore plus(RuleScore other) {
        if (!ruleId.equals(other.ruleId)) {
            throw new IllegalArgumentException("Scores of " + ruleId + " and " + other.ruleId + " do not add up");
        }
        return new RuleScore(ruleId, patterns + other.patterns, found + other.found, alerts + other.alerts,
                truePositives + other.truePositives, onNearMisses + other.onNearMisses,
                besideOtherPatterns + other.besideOtherPatterns);
    }

    int falsePositives() {
        return alerts - truePositives;
    }

    int missed() {
        return patterns - found;
    }

    /** The share of the rule's alerts that were right; one when it raised none, as nothing it said was wrong. */
    BigDecimal precision() {
        return alerts == 0 ? BigDecimal.ONE.setScale(SCALE) : ratio(truePositives, alerts);
    }

    /** The share of the rule's patterns it found. */
    BigDecimal recall() {
        return patterns == 0 ? BigDecimal.ONE.setScale(SCALE) : ratio(found, patterns);
    }

    BigDecimal f1() {
        BigDecimal sum = precision().add(recall());
        return sum.signum() == 0 ? BigDecimal.ZERO.setScale(SCALE)
                : precision().multiply(recall()).multiply(BigDecimal.TWO).divide(sum, SCALE, RoundingMode.HALF_EVEN);
    }

    private static List<Label> labelsOf(String ruleId, Expectation expectation, List<Label> labels) {
        return labels.stream()
                .filter(label -> label.pattern().ruleId().equals(ruleId) && label.expectation() == expectation)
                .toList();
    }

    static boolean hitsAny(RaisedAlert alert, List<Label> labels) {
        return labels.stream().anyMatch(label -> hits(alert, label));
    }

    static boolean hits(RaisedAlert alert, Label label) {
        return label.subject().value().equals(alert.accountId()) && sharesAnEvent(alert, label);
    }

    private static boolean sharesAnEvent(RaisedAlert alert, Label label) {
        Set<UUID> labelled = label.eventIds().stream().map(EventId::value).collect(Collectors.toSet());
        return alert.triggeringEventIds().stream().anyMatch(labelled::contains);
    }

    private static <T> int count(List<T> items, Predicate<T> condition) {
        return Math.toIntExact(items.stream().filter(condition).count());
    }

    private static BigDecimal ratio(int part, int whole) {
        return BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), SCALE, RoundingMode.HALF_EVEN);
    }
}
