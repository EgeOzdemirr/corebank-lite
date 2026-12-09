package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.outbox.OutboxHeaders;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;

/** Reads a topic from the beginning with a fresh consumer group, the way a new consumer such as P4 would. */
final class TopicReader {

    private static final Duration POLL = Duration.ofMillis(200);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private final String bootstrapServers;

    TopicReader(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    /** Waits until {@code expected} messages with one of {@code partitionKeys} arrived; returns them all. */
    List<ConsumerRecord<String, String>> readKeys(String topic, Set<String> partitionKeys, int expected) {
        List<ConsumerRecord<String, String>> received = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProperties())) {
            consumer.subscribe(List.of(topic));
            await().atMost(READ_TIMEOUT).until(() -> {
                consumer.poll(POLL).forEach(message -> {
                    if (partitionKeys.contains(message.key())) {
                        received.add(message);
                    }
                });
                return received.size() >= expected;
            });
            // A short extra poll, so a duplicate sent right after the expected messages would be seen too.
            consumer.poll(POLL).forEach(message -> {
                if (partitionKeys.contains(message.key())) {
                    received.add(message);
                }
            });
        }
        return received;
    }

    /** Event ids per partition key, in the order the key's partition delivered them. */
    static Map<String, List<UUID>> eventIdsByKey(List<ConsumerRecord<String, String>> messages) {
        Map<String, List<UUID>> byKey = new LinkedHashMap<>();
        messages.forEach(message -> byKey.computeIfAbsent(message.key(), key -> new ArrayList<>())
                .add(UUID.fromString(header(message, OutboxHeaders.EVENT_ID))));
        return byKey;
    }

    static String header(ConsumerRecord<String, String> message, String name) {
        Header header = message.headers().lastHeader(name);
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private Map<String, Object> consumerProperties() {
        return Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "relay-test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    }
}
