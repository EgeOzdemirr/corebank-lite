package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import static io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay.TopicReader.eventIdsByKey;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.ScheduledJobMetrics;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Two relay instances on one outbox while the business keeps writing: every event reaches Kafka exactly once and the
 * events of a partition key arrive in the order they were written. Small batches force the instances to interleave.
 */
@RelayIntegrationTest
class OutboxRelayConcurrencyIT {

    private static final int KEYS = 5;
    private static final int EVENTS_PER_KEY = 40;
    private static final int SMALL_BATCH = 7;

    @Autowired
    private JdbcOutboxRelayStore store;

    @Autowired
    private KafkaOrderedSender sender;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private Clock clock;

    @Autowired
    private ScheduledJobMetrics jobMetrics;

    @Autowired
    private FieldCipher cipher;

    @Test
    void twoInstances_publishEveryEventExactlyOnceAndInOrderPerKey() throws Exception {
        OutboxRelayProperties smallBatches = new OutboxRelayProperties(true, SMALL_BATCH, Duration.ofSeconds(6),
                Duration.ofDays(7), 100);
        List<OutboxRelay> instances = List.of(
                new OutboxRelay(store, sender, transactionTemplate, smallBatches, clock, jobMetrics),
                new OutboxRelay(store, sender, transactionTemplate, smallBatches, clock, jobMetrics));
        OutboxRows rows = new OutboxRows(jdbcClient, cipher);
        List<String> keys = IntStream.range(0, KEYS).mapToObj(index -> UUID.randomUUID().toString()).toList();
        Map<String, List<UUID>> written = new LinkedHashMap<>();
        AtomicBoolean writing = new AtomicBoolean(true);
        ExecutorService threads = Executors.newFixedThreadPool(instances.size() + 1);

        try {
            Future<?> writer = threads.submit(() -> {
                for (int round = 0; round < EVENTS_PER_KEY; round++) {
                    keys.forEach(key -> written.computeIfAbsent(key, any -> new ArrayList<>())
                            .add(rows.addUnpublished(key)));
                }
                writing.set(false);
            });
            List<Future<?>> relays = instances.stream()
                    .<Future<?>>map(instance -> threads.submit(() -> relayUntilDrained(instance, writing, keys)))
                    .toList();
            writer.get(60, TimeUnit.SECONDS);
            for (Future<?> relay : relays) {
                relay.get(60, TimeUnit.SECONDS);
            }
        } finally {
            threads.shutdownNow();
        }

        Map<String, List<UUID>> delivered = eventIdsByKey(new TopicReader(kafka.getBootstrapServers())
                .readKeys(OutboxRows.TOPIC, Set.copyOf(keys), KEYS * EVENTS_PER_KEY));
        keys.forEach(key -> assertThat(delivered.get(key)).containsExactlyElementsOf(written.get(key)));
    }

    private void relayUntilDrained(OutboxRelay instance, AtomicBoolean writing, List<String> keys) {
        while (writing.get() || unpublishedOf(keys) > 0) {
            instance.relayRound();
        }
    }

    private long unpublishedOf(List<String> keys) {
        return jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE published_at IS NULL "
                        + "AND partition_key IN (:keys)")
                .param("keys", keys)
                .query(Long.class)
                .single();
    }
}
