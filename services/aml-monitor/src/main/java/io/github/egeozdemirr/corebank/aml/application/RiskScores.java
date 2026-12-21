package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;

/** The latest risk score of each customer, with its breakdown (K20). */
public interface RiskScores {

    /** Replaces the customer's score and breakdown with the given ones. */
    void replace(RiskScore score);
}
