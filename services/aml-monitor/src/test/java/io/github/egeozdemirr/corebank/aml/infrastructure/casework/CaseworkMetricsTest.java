package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The gauges the alarm CorebankAmlCaseAwaitingApproval reads (ADR-0032). */
class CaseworkMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void theAgeOfTheOldestProposal_isReadAtEveryScrape() {
        AtomicReference<Optional<Instant>> oldest = new AtomicReference<>(Optional.empty());
        ClosureBacklog backlog = oldest::get;
        CaseworkMetrics metrics = new CaseworkMetrics(backlog, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(1),
                meters);

        assertThat(metrics).isNotNull();
        assertThat(gauge(CaseworkMetrics.OLDEST_AWAITING_APPROVAL)).isZero();
        oldest.set(Optional.of(NOW.minus(Duration.ofHours(25))));
        assertThat(gauge(CaseworkMetrics.OLDEST_AWAITING_APPROVAL)).isEqualTo(Duration.ofHours(25).toSeconds());
        assertThat(gauge(CaseworkMetrics.APPROVAL_ALERT_AFTER)).isEqualTo(Duration.ofDays(1).toSeconds());
    }

    private long gauge(String name) {
        return Math.round(meters.get(name).gauge().value());
    }
}
