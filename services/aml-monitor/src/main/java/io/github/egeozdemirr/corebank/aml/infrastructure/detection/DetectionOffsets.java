package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.stereotype.Component;

/**
 * Asks Kafka how far detection has come: what it committed against where its topics end. The consumers' own lag metric
 * does not say it: an event that fails again and again counts as read each time, and a consumer that cannot connect
 * has no lag. Only offsets are read, no message. The consumer names detection's group but subscribes to nothing, so it
 * never joins the group and detection does not notice.
 */
@Component
class DetectionOffsets {

    private static final String CLIENT = "-progress";
    private static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(10);

    private final ConsumerFactory<?, ?> consumers;
    private final String detectionGroup;

    DetectionOffsets(ConsumerFactory<?, ?> consumers,
                     @Value("${spring.kafka.streams.application-id}") String detectionGroup) {
        this.consumers = consumers;
        this.detectionGroup = detectionGroup;
    }

    /** Every partition detection reads. */
    List<PartitionProgress> read() {
        try (Consumer<?, ?> consumer = consumer()) {
            Set<TopicPartition> partitions = MonitoredTopics.names().stream()
                    .flatMap(topic -> partitionsOf(topic, consumer).stream()).collect(Collectors.toSet());
            // Committed before the ends: an event processed in between can only make detection look behind for a moment,
            // never ahead.
            Map<TopicPartition, OffsetAndMetadata> committed = consumer.committed(partitions, ANSWER_TIMEOUT);
            Map<TopicPartition, Long> beginnings = consumer.beginningOffsets(partitions, ANSWER_TIMEOUT);
            Map<TopicPartition, Long> ends = consumer.endOffsets(partitions, ANSWER_TIMEOUT);
            return partitions.stream().map(partition -> new PartitionProgress(partition,
                    processedUpTo(committed.get(partition), beginnings.get(partition)), ends.get(partition))).toList();
        }
    }

    private static List<TopicPartition> partitionsOf(String topic, Consumer<?, ?> consumer) {
        List<TopicPartition> partitions = consumer.partitionsFor(topic, ANSWER_TIMEOUT).stream()
                .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
        if (partitions.isEmpty()) {
            throw new IllegalStateException("Kafka shows no partition of " + topic);
        }
        return partitions;
    }

    /** Without a commit nothing of the partition has been processed: detection starts at its beginning. */
    private static long processedUpTo(OffsetAndMetadata committed, long beginning) {
        return committed == null ? beginning : committed.offset();
    }

    /**
     * To the very end of the topics, also past a transaction that nobody ends: what waits behind it is not processed.
     */
    private Consumer<?, ?> consumer() {
        Properties settings = new Properties();
        settings.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_uncommitted");
        settings.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, Boolean.toString(false));
        return consumers.createConsumer(detectionGroup, detectionGroup, CLIENT, settings);
    }

    /**
     * How far detection has come in one partition.
     *
     * @param processedUpTo the offset of the first event detection has not finished
     * @param end           the offset the next event will get; equal to processedUpTo when nothing waits
     */
    record PartitionProgress(TopicPartition partition, long processedUpTo, long end) {
    }
}
