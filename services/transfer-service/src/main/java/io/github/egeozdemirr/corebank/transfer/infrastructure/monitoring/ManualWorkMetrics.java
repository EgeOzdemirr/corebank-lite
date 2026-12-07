package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;

/**
 * Gauges of the work only a person can finish (ADR-0018), read from the database at every scrape, so a restart
 * changes nothing: the size of each review queue per reason (ADR-0005, ADR-0016), and how long the oldest reversal has
 * been waiting for a checker, next to the limit its alarm compares it with.
 */
final class ManualWorkMetrics {

    static final String REVIEW_QUEUE_SIZE_METER = "corebank.review.queue.size";
    static final String OLDEST_AWAITING_APPROVAL_METER = "corebank.reversals.awaiting.approval.oldest.age";
    static final String APPROVAL_ALERT_AFTER_METER = "corebank.reversals.awaiting.approval.alert.after";
    static final String QUEUE_TAG = "queue";
    static final String REASON_TAG = "reason";
    private static final String SECONDS = "seconds";

    private final ManualWorkStatistics statistics;
    private final Clock clock;

    ManualWorkMetrics(ManualWorkStatistics statistics, Clock clock, ManualWorkMonitoringProperties properties,
                      MeterRegistry meters) {
        this.statistics = statistics;
        this.clock = clock;
        for (ReviewQueue queue : ReviewQueue.values()) {
            for (ReviewReason reason : ReviewReason.values()) {
                Gauge.builder(REVIEW_QUEUE_SIZE_METER, () -> statistics.reviewQueueSize(queue, reason))
                        .description("Transfers or reversals waiting on a review queue for a person")
                        .tag(QUEUE_TAG, queue.label())
                        .tag(REASON_TAG, reason.name())
                        .register(meters);
            }
        }
        Gauge.builder(OLDEST_AWAITING_APPROVAL_METER, this, ManualWorkMetrics::oldestAwaitingApprovalAgeSeconds)
                .description("How long the oldest reversal request has been waiting for a checker; zero if none waits")
                .baseUnit(SECONDS)
                .register(meters);
        long alertAfterSeconds = properties.reversalApprovalAlertAfter().toSeconds();
        Gauge.builder(APPROVAL_ALERT_AFTER_METER, () -> alertAfterSeconds)
                .description("How long a reversal request may wait for a checker before the alarm fires")
                .baseUnit(SECONDS)
                .register(meters);
    }

    long oldestAwaitingApprovalAgeSeconds() {
        return statistics.oldestReversalAwaitingApprovalRequestedAt()
                .map(requestedAt -> Duration.between(requestedAt, clock.instant()).toSeconds())
                .orElse(0L);
    }
}
