package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import io.github.egeozdemirr.corebank.transfer.support.MutableClock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ManualWorkMetricsTest {

    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Duration ALERT_AFTER = Duration.ofHours(24);

    private final FakeStatistics statistics = new FakeStatistics();
    private final MeterRegistry meters = new SimpleMeterRegistry();

    ManualWorkMetricsTest() {
        new ManualWorkMetrics(statistics, new MutableClock(NOW), new ManualWorkMonitoringProperties(ALERT_AFTER),
                meters);
    }

    @Test
    void everyQueueAndReason_hasItsOwnSeriesFromStartup() {
        for (ReviewQueue queue : ReviewQueue.values()) {
            for (ReviewReason reason : ReviewReason.values()) {
                assertThat(queueSize(queue, reason)).isZero();
            }
        }
    }

    @Test
    void queueSize_isReadAtEveryScrape() {
        statistics.queueSizes.put(key(ReviewQueue.REVERSAL, ReviewReason.POSTING_ALREADY_REVERSED), 2L);

        assertThat(queueSize(ReviewQueue.REVERSAL, ReviewReason.POSTING_ALREADY_REVERSED)).isEqualTo(2);
        assertThat(queueSize(ReviewQueue.TRANSFER, ReviewReason.POSTING_ALREADY_REVERSED)).isZero();

        statistics.queueSizes.put(key(ReviewQueue.REVERSAL, ReviewReason.POSTING_ALREADY_REVERSED), 3L);

        assertThat(queueSize(ReviewQueue.REVERSAL, ReviewReason.POSTING_ALREADY_REVERSED)).isEqualTo(3);
    }

    @Test
    void oldestAwaitingApproval_isItsAgeOrZeroWhenNoneWaits() {
        assertThat(gauge(ManualWorkMetrics.OLDEST_AWAITING_APPROVAL_METER)).isZero();

        statistics.oldestAwaitingApproval = Optional.of(NOW.minus(Duration.ofHours(30)));

        assertThat(gauge(ManualWorkMetrics.OLDEST_AWAITING_APPROVAL_METER))
                .isEqualTo(Duration.ofHours(30).toSeconds());
    }

    @Test
    void alertLimit_isExportedForTheAlarm() {
        assertThat(gauge(ManualWorkMetrics.APPROVAL_ALERT_AFTER_METER)).isEqualTo(ALERT_AFTER.toSeconds());
    }

    @Test
    void alertLimit_mustBePositive() {
        assertThatThrownBy(() -> new ManualWorkMonitoringProperties(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reversal-approval-alert-after");
        assertThatThrownBy(() -> new ManualWorkMonitoringProperties(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private long queueSize(ReviewQueue queue, ReviewReason reason) {
        return (long) meters.get(ManualWorkMetrics.REVIEW_QUEUE_SIZE_METER)
                .tag(ManualWorkMetrics.QUEUE_TAG, queue.label())
                .tag(ManualWorkMetrics.REASON_TAG, reason.name())
                .gauge().value();
    }

    private long gauge(String name) {
        return (long) meters.get(name).gauge().value();
    }

    private static String key(ReviewQueue queue, ReviewReason reason) {
        return queue.name() + "/" + reason.name();
    }

    private static final class FakeStatistics implements ManualWorkStatistics {

        private final Map<String, Long> queueSizes = new HashMap<>();
        private Optional<Instant> oldestAwaitingApproval = Optional.empty();

        @Override
        public long reviewQueueSize(ReviewQueue queue, ReviewReason reason) {
            return queueSizes.getOrDefault(key(queue, reason), 0L);
        }

        @Override
        public Optional<Instant> oldestReversalAwaitingApprovalRequestedAt() {
            return oldestAwaitingApproval;
        }
    }
}
