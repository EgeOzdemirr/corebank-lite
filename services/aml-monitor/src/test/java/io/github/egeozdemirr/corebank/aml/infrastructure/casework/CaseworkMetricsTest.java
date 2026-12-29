package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The gauges about proposed closures; the alarm CorebankAmlCaseAwaitingApproval reads two of them (ADR-0032). */
class CaseworkMetricsTest {

    private static final Duration LIMIT = Duration.ofDays(1);

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final AtomicReference<List<Instant>> proposals = new AtomicReference<>(List.of());
    private CaseworkMetrics metrics;

    @BeforeEach
    void register() {
        metrics = new CaseworkMetrics(proposals::get, Clock.fixed(NOW, ZoneOffset.UTC), LIMIT, meters);
    }

    @Test
    void theAgeOfTheOldestProposal_isReadAtEveryScrape() {
        assertThat(metrics).isNotNull();
        assertThat(gauge(CaseworkMetrics.OLDEST_AWAITING_APPROVAL)).isZero();
        proposals.set(List.of(NOW.minus(Duration.ofHours(25)), NOW));
        assertThat(gauge(CaseworkMetrics.OLDEST_AWAITING_APPROVAL)).isEqualTo(Duration.ofHours(25).toSeconds());
        assertThat(gauge(CaseworkMetrics.APPROVAL_ALERT_AFTER)).isEqualTo(LIMIT.toSeconds());
    }

    /** The alarm fires above the limit, not at it, and so does the count. */
    @Test
    void whatWaitedLongerThanAllowed_isCountedApart() {
        assertThat(waiting(CaseworkMetrics.WITHIN_LIMIT)).isZero();
        assertThat(waiting(CaseworkMetrics.OVER_LIMIT)).isZero();

        proposals.set(List.of(NOW.minus(LIMIT).minusSeconds(1), NOW.minus(LIMIT), NOW));

        assertThat(waiting(CaseworkMetrics.WITHIN_LIMIT)).isEqualTo(2);
        assertThat(waiting(CaseworkMetrics.OVER_LIMIT)).isOne();
    }

    private long waiting(String waiting) {
        return Math.round(meters.get(CaseworkMetrics.AWAITING_APPROVAL).tag(CaseworkMetrics.WAITING_TAG, waiting)
                .gauge().value());
    }

    private long gauge(String name) {
        return Math.round(meters.get(name).gauge().value());
    }
}
