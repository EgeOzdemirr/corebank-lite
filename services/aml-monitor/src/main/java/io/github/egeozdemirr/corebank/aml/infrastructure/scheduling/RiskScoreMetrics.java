package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.CalculateRiskScoresService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/**
 * Alerts that count towards no customer's risk score, because aml-monitor has not seen their account's opening
 * ({@code aml_alerts_without_customer}), read from the database at every scrape (ADR-0028). Briefly above zero when an
 * opening arrives after its account's alerts; a value that stays says openings are missing.
 */
@Component
class RiskScoreMetrics implements MeterBinder {

    static final String WITHOUT_CUSTOMER = "aml.alerts.without.customer";

    private final CalculateRiskScoresService riskScores;

    RiskScoreMetrics(CalculateRiskScoresService riskScores) {
        this.riskScores = riskScores;
    }

    @Override
    public void bindTo(MeterRegistry meters) {
        Gauge.builder(WITHOUT_CUSTOMER, riskScores, CalculateRiskScoresService::countAlertsWithoutCustomer)
                .description("Alerts on accounts whose opening is not known: they count towards no risk score")
                .register(meters);
    }
}
