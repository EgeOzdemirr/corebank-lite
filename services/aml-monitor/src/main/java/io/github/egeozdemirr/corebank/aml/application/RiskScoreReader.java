package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import java.util.Optional;

/** Reads a customer's latest risk score with its breakdown (ADR-0028, K20). */
public interface RiskScoreReader {

    Optional<RiskScore> find(CustomerId customer);
}
