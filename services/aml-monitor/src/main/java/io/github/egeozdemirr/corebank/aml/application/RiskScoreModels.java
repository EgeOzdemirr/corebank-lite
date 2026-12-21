package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import java.time.Instant;
import java.util.Optional;

/** Every risk score model version the service has run with; append-only (ADR-0028). */
public interface RiskScoreModels {

    void addIfAbsent(RiskScoreModel model, Instant registeredAt);

    Optional<RiskScoreModel> find(int version);
}
