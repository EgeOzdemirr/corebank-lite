package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModelConflictException;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the configured risk score model in force at start-up. Once registered, a version keeps its half-life; a version
 * configured with another one stops the start, as a changed rule version does (ADR-0028).
 */
@Service
public class RiskScoreModelService {

    private final RiskScoreModels models;
    private final Clock clock;

    public RiskScoreModelService(RiskScoreModels models, Clock clock) {
        this.models = models;
        this.clock = clock;
    }

    @Transactional
    public RiskScoreModel register(RiskScoreModel configured) {
        models.addIfAbsent(configured, clock.instant());
        RiskScoreModel registered = models.find(configured.version())
                .orElseThrow(() -> new IllegalStateException("risk score model v" + configured.version()
                        + " was not registered"));
        if (!registered.equals(configured)) {
            throw new RiskScoreModelConflictException(configured, registered);
        }
        return registered;
    }
}
