package io.github.egeozdemirr.corebank.aml.support;

import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;

/** Publishes as a relay would, with the {@code eventId} header, and reads topics from the beginning. */
public final class TopicClient {

    public static final String EVENT_ID_HEADER = "eventId";
    private static final Duration POLL = Duration.ofMillis(200);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

    private final String bootstrapServers;

    public TopicClient(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public void publish(String topic, String key, String message, UUID eventId) {
        try (KafkaProducer<String, String> producer = producer(Map.of())) {
            producer.send(event(topic, key, message, eventId));
        }
    }

    /** Publishes in a transaction, as detection does; Kafka puts its marker behind the message. */
    public void publishInTransaction(String topic, String key, String message, UUID eventId) {
        try (KafkaProducer<String, String> producer = producer(Map.of(
                ProducerConfig.TRANSACTIONAL_ID_CONFIG, "aml-monitor-test-" + eventId))) {
            producer.initTransactions();
            producer.beginTransaction();
            producer.send(event(topic, key, message, eventId));
            producer.commitTransaction();
        }
    }

    private static ProducerRecord<String, String> event(String topic, String key, String message, UUID eventId) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, message);
        record.headers().add(EVENT_ID_HEADER, eventId.toString().getBytes(StandardCharsets.UTF_8));
        return record;
    }

    private KafkaProducer<String, String> producer(Map<String, Object> furtherSettings) {
        Map<String, Object> settings = new HashMap<>(furtherSettings);
        settings.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        settings.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        settings.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new KafkaProducer<>(settings);
    }

    /**
     * Waits until the committed messages of {@code topic} satisfy {@code condition} and returns them all. Only
     * committed ones: Kafka Streams writes in transactions (exactly once).
     */
    public List<ConsumerRecord<byte[], byte[]>> readUntil(String topic,
                                                           Predicate<List<ConsumerRecord<byte[], byte[]>>> condition) {
        List<ConsumerRecord<byte[], byte[]>> received = new ArrayList<>();
        try (KafkaConsumer<byte[], byte[]> consumer = consumer(topic)) {
            await().atMost(READ_TIMEOUT).until(() -> {
                consumer.poll(POLL).forEach(received::add);
                return condition.test(received);
            });
        }
        return received;
    }

    /** What the topic holds, read for at most {@code time}: for a condition the caller checks again and again. */
    public List<ConsumerRecord<byte[], byte[]>> readFor(String topic, Duration time) {
        List<ConsumerRecord<byte[], byte[]>> received = new ArrayList<>();
        long deadline = System.nanoTime() + time.toNanos();
        try (KafkaConsumer<byte[], byte[]> consumer = consumer(topic)) {
            while (System.nanoTime() < deadline) {
                consumer.poll(POLL).forEach(received::add);
            }
        }
        return received;
    }

    private KafkaConsumer<byte[], byte[]> consumer(String topic) {
        KafkaConsumer<byte[], byte[]> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "aml-monitor-test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class));
        consumer.subscribe(List.of(topic));
        return consumer;
    }

    public static String text(byte[] value) {
        return value == null ? null : new String(value, StandardCharsets.UTF_8);
    }
}
