package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The parties' hold and the jobs that keep, release and erase them (ADR-0030).
 *
 * @param hold                 how long after it was recorded a transfer's parties are released
 * @param lateArrivalAllowance how far detection may run behind the holding consumer; the hold must outlast the
 *                             longest rule window, this and the job's interval together, or the service does not start
 * @param interval             how often the hold job runs: keep, mark unavailable, release
 * @param initialDelay         wait after the start before its first run
 * @param lockAtMostFor        how long a run's lock holds if its instance dies
 * @param batchSize            rows per transaction
 */
@ConfigurationProperties("corebank.aml.parties")
public record PartyHoldProperties(Duration hold, Duration lateArrivalAllowance, Duration interval,
                                  Duration initialDelay, Duration lockAtMostFor, int batchSize) {

    public PartyHoldProperties {
        Objects.requireNonNull(hold, "hold");
        Objects.requireNonNull(lateArrivalAllowance, "lateArrivalAllowance");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
    }
}
