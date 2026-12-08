package io.github.egeozdemirr.corebank.account.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunReader;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCheck;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * The imbalances of the latest reconciliation run, per check (ADR-0023): what {@code CorebankLedgerImbalance} reads.
 * The value is read from the database at every scrape, not kept in memory: a restart does not reset it, and every
 * instance reports the same run whichever instance ran it. Before the first run the value is zero.
 */
@Component
final class ReconciliationMetrics {

    static final String IMBALANCES_METER = "corebank.reconciliation.imbalances";
    static final String CHECK_TAG = "check";

    private final ReconciliationRunReader runs;

    ReconciliationMetrics(ReconciliationRunReader runs, MeterRegistry meters) {
        this.runs = runs;
        for (ImbalanceCheck check : ImbalanceCheck.values()) {
            Gauge.builder(IMBALANCES_METER, this, metrics -> metrics.latestImbalances(check))
                    .description("Imbalances the latest reconciliation run found, per check; zero before any run")
                    .tag(CHECK_TAG, check.name().toLowerCase(Locale.ROOT))
                    .register(meters);
        }
    }

    int latestImbalances(ImbalanceCheck check) {
        return runs.findLatest().map(run -> run.imbalances().of(check)).orElse(0);
    }
}
