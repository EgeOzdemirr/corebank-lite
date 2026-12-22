package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * How many sanctions matches the whitelist kept from raising an alert (ADR-0031):
 * {@code aml_sanctions_matches_suppressed_total}, from zero at the start. A retried transaction counts its matches
 * again; the exact record is the suppression events.
 */
final class SuppressionMetrics {

    static final String SUPPRESSED = "aml.sanctions.matches.suppressed";

    private SuppressionMetrics() {
    }

    static Counter register(MeterRegistry meters) {
        return Counter.builder(SUPPRESSED)
                .description("Sanctions matches that raised no alert because an approved whitelist entry covers them")
                .register(meters);
    }
}
