package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.RaisedAlert;
import io.github.egeozdemirr.corebank.generator.domain.EventId;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Label;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * One rule's result on labelled traffic (docs/aml-evaluation.md). An alert hits a label when it is on the label's
 * account and shares a triggering event with it. Alerts that hit a known blind spot are left out: the activity is
 * suspicious, so such an alert is not a false positive, and it is not the rule's own pattern either (see
 * {@link BlindSpotScore}). A true positive hits a suspicious pattern of its rule. An alert that hit one of the rule's
 * own near misses is a false positive: that is what near misses test. Of the other alerts, one whose triggering events
 * all belong to labelled patterns (any rule's pattern, near miss or blind spot) is a pattern overlap, counted neither
 * as a true nor as a false positive: an account on the other side of two schemes really did what the rule looks for,
 * as mule accounts serving more than one scheme do (ADR-0028, amendment of 2026-12-21). One triggering event of normal
 * traffic keeps an alert a false positive, beside other patterns when another of its events is labelled. A suspicious
 * pattern no alert of its rule hit is missed.
 *
 * <p>Name matches (R05) are judged once per account and listed entry, as an analyst decides them, however many alerts
 * the match raised (ADR-0031, amendment of 2026-12-22). A name is the listed party's or it is not, whatever else its
 * account did, so a name match is never left out for a blind spot and never a pattern overlap.
 *
 * @param patterns suspicious patterns labelled for the rule
 * @param found those an alert of the rule hit
 * @param alerts alerts the rule raised, apart from those on blind spots
 * @param decisions what the alerts ask an analyst to decide: each account and entry of a name match once, and every
 *     other alert on its own; the counts below are of decisions
 * @param alertsOnFalsePositives the alerts behind the false positives
 * @param truePositives alerts that hit a suspicious pattern of the rule
 * @param onNearMisses false positives that hit one of the rule's near misses
 * @param besideOtherPatterns other false positives triggered by an event of a labelled pattern and one of normal
 *     traffic
 * @param patternOverlaps alerts triggered only by events of labelled patterns, none the rule's own: neither true nor
 *     false positives
 */
record RuleScore(String ruleId, int patterns, int found, int alerts, int decisions, int alertsOnFalsePositives,
                 int truePositives, int onNearMisses, int besideOtherPatterns, int patternOverlaps) {

    private static final int SCALE = 3;

    static RuleScore of(String ruleId, List<Label> labels, List<RaisedAlert> alerts) {
        List<Label> patterns = labelsOf(ruleId, Expectation.SUSPICIOUS, labels);
        List<Label> nearMisses = labelsOf(ruleId, Expectation.NEAR_MISS, labels);
        List<Label> blindSpots = labels.stream().filter(label -> label.expectation() == Expectation.EXPECTED_MISS)
                .toList();
        Set<UUID> labelledEvents = labels.stream().flatMap(label -> label.eventIds().stream()).map(EventId::value)
                .collect(Collectors.toSet());
        List<RaisedAlert> raised = alerts.stream()
                .filter(alert -> alert.ruleId().equals(ruleId))
                .filter(alert -> isNameMatch(alert) || !hitsAny(alert, blindSpots)).toList();
        Collection<RaisedAlert> decisions = raised.stream()
                .collect(Collectors.toMap(RaisedAlert::decidedAs, Function.identity(), RaisedAlert::with,
                        LinkedHashMap::new)).values();
        List<RaisedAlert> wrong = decisions.stream().filter(alert -> !hitsAny(alert, patterns)).toList();
        List<RaisedAlert> notOnNearMisses = wrong.stream().filter(alert -> !hitsAny(alert, nearMisses)).toList();
        List<RaisedAlert> overlaps = notOnNearMisses.stream()
                .filter(alert -> !isNameMatch(alert) && labelledEvents.containsAll(alert.triggeringEventIds()))
                .toList();
        Set<Object> falsePositives = wrong.stream().filter(alert -> !overlaps.contains(alert))
                .map(RaisedAlert::decidedAs).collect(Collectors.toSet());
        return new RuleScore(ruleId, patterns.size(),
                count(patterns, label -> raised.stream().anyMatch(alert -> hits(alert, label))),
                raised.size(), decisions.size(),
                count(raised, alert -> falsePositives.contains(alert.decidedAs())),
                decisions.size() - wrong.size(), wrong.size() - notOnNearMisses.size(),
                count(notOnNearMisses, alert -> !overlaps.contains(alert)
                        && alert.triggeringEventIds().stream().anyMatch(labelledEvents::contains)),
                overlaps.size());
    }

    /** Both results together, as if one run had held the traffic of both: precision and recall over all of it. */
    RuleScore plus(RuleScore other) {
        if (!ruleId.equals(other.ruleId)) {
            throw new IllegalArgumentException("Scores of " + ruleId + " and " + other.ruleId + " do not add up");
        }
        return new RuleScore(ruleId, patterns + other.patterns, found + other.found, alerts + other.alerts,
                decisions + other.decisions, alertsOnFalsePositives + other.alertsOnFalsePositives,
                truePositives + other.truePositives, onNearMisses + other.onNearMisses,
                besideOtherPatterns + other.besideOtherPatterns, patternOverlaps + other.patternOverlaps);
    }

    int falsePositives() {
        return decisions - truePositives - patternOverlaps;
    }

    int missed() {
        return patterns - found;
    }

    /**
     * The share of the rule's true and false positives that were right; one when it raised none, as nothing it said
     * was wrong. Pattern overlaps are neither.
     */
    BigDecimal precision() {
        int judged = truePositives + falsePositives();
        return judged == 0 ? BigDecimal.ONE.setScale(SCALE) : ratio(truePositives, judged);
    }

    /**
     * Precision as defined before 2026-12-21, every pattern overlap a false positive: reported beside
     * {@link #precision()}, never held to a bound.
     */
    BigDecimal precisionCountingOverlapsAsFalse() {
        return decisions == 0 ? BigDecimal.ONE.setScale(SCALE) : ratio(truePositives, decisions);
    }

    /** The share of a name-matching rule's alerts that were on truly listed parties: reported, never bounded. */
    BigDecimal shareOfAlertsOnListedParties() {
        return alerts == 0 ? BigDecimal.ONE.setScale(SCALE) : ratio(alerts - alertsOnFalsePositives, alerts);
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

    private static boolean isNameMatch(RaisedAlert alert) {
        return alert.groupingKey().isPresent();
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
