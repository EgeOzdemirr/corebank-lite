package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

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
 */
@Component
class OutboxRelay {

    private final JdbcOutboxRelayStore store;
    private final KafkaOrderedSender sender;
    private final TransactionTemplate transactionTemplate;
    private final OutboxRelayProperties properties;
    private final Clock clock;

    OutboxRelay(JdbcOutboxRelayStore store, KafkaOrderedSender sender, TransactionTemplate transactionTemplate,
                OutboxRelayProperties properties, Clock clock) {
        this.store = store;
        this.sender = sender;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${corebank.outbox.relay.poll-interval}")
    void relayOnSchedule() {
        if (properties.enabled()) {
            relayBacklog();
        }
    }

    /** Rounds until one publishes less than a full batch: the backlog is drained or Kafka is not answering. */
    void relayBacklog() {
        int published = relayRound();
        while (published == properties.batchSize()) {
            published = relayRound();
        }
    }

    /** One round in one transaction; returns how many events Kafka acknowledged. */
    int relayRound() {
        Integer published = transactionTemplate.execute(status -> publishClaimedBatch());
        return published == null ? 0 : published;
    }

    private int publishClaimedBatch() {
        List<PendingOutboxEvent> claimed = store.claimBatch(properties.batchSize());
        if (claimed.isEmpty()) {
            return 0;
        }
        Set<UUID> acknowledged = sender.send(withoutEventsBehindOtherInstances(claimed));
        store.markPublished(acknowledged, clock.instant());
        return acknowledged.size();
    }

    private List<PendingOutboxEvent> withoutEventsBehindOtherInstances(List<PendingOutboxEvent> claimed) {
        Map<String, Long> oldestElsewhere = store.oldestUnpublishedOutside(claimed);
        return claimed.stream()
                .filter(event -> event.sequenceNumber()
                        < oldestElsewhere.getOrDefault(event.partitionKey(), Long.MAX_VALUE))
                .toList();
    }
}
