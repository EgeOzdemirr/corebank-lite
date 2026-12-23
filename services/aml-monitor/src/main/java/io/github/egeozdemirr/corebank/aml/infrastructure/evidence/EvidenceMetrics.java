package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.application.EvidenceFailures;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Counts the closures undone because their evidence pack could not be made or stored
 * ({@code aml_evidence_pack_failures_total}), for the alarm CorebankAmlEvidencePackFailed (ADR-0034). The counter is
 * there from the start: a rate cannot see the first failure of a series that begins with it.
 */
@Component
class EvidenceMetrics implements EvidenceFailures {

    static final String FAILURES = "aml.evidence.pack.failures";

    private static final Logger LOG = LoggerFactory.getLogger(EvidenceMetrics.class);

    private final Counter undoneClosures;

    EvidenceMetrics(MeterRegistry meters) {
        undoneClosures = Counter.builder(FAILURES)
                .description("Approved closures undone because their evidence pack was not made or stored")
                .register(meters);
    }

    @Override
    public void notKept(CaseId id) {
        undoneClosures.increment();
        LOG.error("Case {} stays open: its evidence pack was not kept", id);
    }
}
