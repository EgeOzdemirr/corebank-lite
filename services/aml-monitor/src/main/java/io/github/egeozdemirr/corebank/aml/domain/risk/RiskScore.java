package io.github.egeozdemirr.corebank.aml.domain.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * A customer's risk score at a point in time, with its breakdown (ADR-0028, decision K20): the sum of what each alert
 * on the customer's accounts still contributes, repeats of one sanctions match counted once. The breakdown is kept with
 * the score, so every score can be explained alert by alert and recomputed from them.
 *
 * @param contributions the alerts' contributions, the largest first
 */
public record RiskScore(CustomerId customer, int modelVersion, Instant calculatedAt, BigDecimal score,
                        List<RiskContribution> contributions) {

    public static final int SCALE = 2;
    private static final Comparator<RiskContribution> LARGEST_FIRST = Comparator
            .comparing(RiskContribution::contribution).reversed()
            .thenComparing(contribution -> contribution.alert().alertId().value());

    public RiskScore {
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(calculatedAt, "calculatedAt");
        Objects.requireNonNull(score, "score");
        contributions = List.copyOf(contributions);
    }

    /** The customer's score as of the given time, from the alerts on their accounts. */
    public static RiskScore of(CustomerId customer, RiskScoreModel model, Instant asOf, List<CustomerAlert> alerts) {
        List<RiskContribution> contributions = CustomerAlert.counted(alerts).stream()
                .map(alert -> RiskContribution.of(alert, model.decayAfter(Duration.between(alert.detectedAt(), asOf))))
                .sorted(LARGEST_FIRST)
                .toList();
        BigDecimal score = contributions.stream().map(RiskContribution::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(SCALE, RoundingMode.HALF_EVEN);
        return new RiskScore(customer, model.version(), asOf, score, contributions);
    }
}
