package io.github.egeozdemirr.corebank.aml.domain.risk;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An alert on one of a customer's accounts, with what it matched if it is a sanctions match (R05). Every payment to a
 * matched party raises an alert of its own, but they all ask one question, whether this party is that listed entry, so
 * together they count once in the risk score, by the latest of them (ADR-0028).
 */
public record CustomerAlert(ScoredAlert alert, Optional<MatchGroupingKey> sanctionsMatch) {

    private static final Comparator<ScoredAlert> LATEST_LAST = Comparator.comparing(ScoredAlert::detectedAt)
            .thenComparing(alert -> alert.alertId().value());

    public CustomerAlert {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(sanctionsMatch, "sanctionsMatch");
    }

    /** The alerts that count: the latest of each sanctions match, and every other alert. */
    static List<ScoredAlert> counted(List<CustomerAlert> alerts) {
        Collection<ScoredAlert> latestOfMatches = alerts.stream()
                .filter(alert -> alert.sanctionsMatch().isPresent())
                .collect(Collectors.toMap(alert -> alert.sanctionsMatch().orElseThrow(), CustomerAlert::alert,
                        (one, other) -> LATEST_LAST.compare(one, other) < 0 ? other : one))
                .values();
        Stream<ScoredAlert> others = alerts.stream().filter(alert -> alert.sanctionsMatch().isEmpty())
                .map(CustomerAlert::alert);
        return Stream.concat(latestOfMatches.stream(), others).toList();
    }
}
