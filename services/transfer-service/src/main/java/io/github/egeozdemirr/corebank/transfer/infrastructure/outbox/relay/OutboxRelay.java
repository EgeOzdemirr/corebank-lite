package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.RunOutcome;
import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.ScheduledJobMetrics;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes outbox rows to Kafka, at least once and in order per partition key (ADR-0007). Every service instance
 * runs it; instances share the work through row locks ({@code FOR UPDATE SKIP LOCKED}) instead of electing a leader.
 *
 * <p>A round claims a batch, drops the rows that would overtake an older row of the same key held by another
 * instance, sends the rest and marks what Kafka acknowledged as published, all in one transaction. If the instance
 * dies before the commit, the rows are unlocked unpublished and sent again: consumers deduplicate on the event id.
 *
 * <p>A run in which Kafka did not acknowledge an event it was sent counts as failed in the job metrics (ADR-0018): the
 * sender handles the error and the event is retried, so nothing else would show that events stopped leaving.
 */
@Component
class OutboxRelay {

    static final String JOB_NAME = "outbox-relay";

    private final JdbcOutboxRelayStore store;
    private final KafkaOrderedSender sender;
    private final TransactionTemplate transactionTemplate;
    private final OutboxRelayProperties properties;
    private final Clock clock;
    private final ScheduledJobMetrics jobMetrics;

    OutboxRelay(JdbcOutboxRelayStore store, KafkaOrderedSender sender, TransactionTemplate transactionTemplate,
                OutboxRelayProperties properties, Clock clock, ScheduledJobMetrics jobMetrics) {
        this.store = store;
        this.sender = sender;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(JOB_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.outbox.relay.poll-interval}")
    void relayOnSchedule() {
        if (properties.enabled()) {
            jobMetrics.runWithOutcome(JOB_NAME, this::relayBacklog);
        }
    }

    /**
     * Rounds until one publishes less than a full batch: the backlog is drained or Kafka is not answering. Fails if
     * Kafka left an event of any round unacknowledged.
     */
    RunOutcome relayBacklog() {
        RelayRound round = relayRound();
        boolean everyEventAcknowledged = round.everyEventAcknowledged();
        while (round.published() == properties.batchSize()) {
            round = relayRound();
            everyEventAcknowledged &= round.everyEventAcknowledged();
        }
        return everyEventAcknowledged ? RunOutcome.SUCCEEDED : RunOutcome.FAILED;
    }

    /**
     * One round in one transaction. Spring returns null from {@code execute} only when the callback may (its result
     * type is {@code T extends @Nullable Object}), and this callback never does.
     */
    RelayRound relayRound() {
        return transactionTemplate.execute(status -> publishClaimedBatch());
    }

    private RelayRound publishClaimedBatch() {
        List<PendingOutboxEvent> claimed = store.claimBatch(properties.batchSize());
        if (claimed.isEmpty()) {
            return RelayRound.NOTHING_SENT;
        }
        List<PendingOutboxEvent> sendable = withoutEventsBehindOtherInstances(claimed);
        Set<UUID> acknowledged = sender.send(sendable);
        store.markPublished(acknowledged, clock.instant());
        return new RelayRound(sendable.size(), acknowledged.size());
    }

    /**
     * @param sent      events sent to Kafka in the round
     * @param published those of them Kafka acknowledged, now marked published
     */
    record RelayRound(int sent, int published) {

        static final RelayRound NOTHING_SENT = new RelayRound(0, 0);

        boolean everyEventAcknowledged() {
            return published == sent;
        }
    }

    private List<PendingOutboxEvent> withoutEventsBehindOtherInstances(List<PendingOutboxEvent> claimed) {
        Map<String, Long> oldestElsewhere = store.oldestUnpublishedOutside(claimed);
        return claimed.stream()
                .filter(event -> event.sequenceNumber()
                        < oldestElsewhere.getOrDefault(event.partitionKey(), Long.MAX_VALUE))
                .toList();
    }
}
