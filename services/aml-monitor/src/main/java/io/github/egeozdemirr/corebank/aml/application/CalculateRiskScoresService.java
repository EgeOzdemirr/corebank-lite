package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Calculates a customer's risk score and stores it with its breakdown (ADR-0028, K20). Scores decay with time, so a
 * job calculates them again on every run, not only when an alert arrives; an alert on an account whose opening
 * arrived late counts from the first run after it.
 */
@Service
public class CalculateRiskScoresService {

    private final ScoredAlerts scoredAlerts;
    private final RiskScores riskScores;
    private final RiskScoreModel model;

    public CalculateRiskScoresService(ScoredAlerts scoredAlerts, RiskScores riskScores, RiskScoreModel model) {
        this.scoredAlerts = scoredAlerts;
        this.riskScores = riskScores;
        this.model = model;
    }

    /** Customers with alerts on accounts whose opening is known: the ones a run scores. */
    public List<CustomerId> customersWithAlerts() {
        return scoredAlerts.customersWithAlerts();
    }

    /** Alerts that count towards no score, as their account's opening is not known (yet). */
    public long countAlertsWithoutCustomer() {
        return scoredAlerts.countWithoutCustomer();
    }

    /**
     * One customer's score and breakdown as of the given time, stored together or not at all. A run passes the same
     * time for every customer, so its scores are comparable.
     */
    @Transactional
    public RiskScore calculate(CustomerId customer, Instant asOf) {
        RiskScore score = RiskScore.of(customer, model, asOf, scoredAlerts.alertsOf(customer));
        riskScores.replace(score);
        return score;
    }
}
