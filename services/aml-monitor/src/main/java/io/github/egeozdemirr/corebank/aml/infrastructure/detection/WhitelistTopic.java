package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.application.PublishedWhitelist;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the compacted whitelist topic from its beginning to its end, as detection's table is built from it (ADR-0031).
 * The topic itself is read, not detection's store: an instance holds only its own partitions there, and none while it
 * restores them. No partition is subscribed and no offset committed, so detection and other instances never notice.
 */
@Component
class WhitelistTopic implements PublishedWhitelist {

    private static final String TOPIC = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.topic();
    /** Under the service's group prefix (ADR-0010), although nothing is ever stored for the group. */
    private static final String GROUP = "corebank.aml-monitor.whitelist-restatement";
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration POLL = Duration.ofSeconds(1);

    private final ConsumerFactory<?, ?> consumers;
    private final WhitelistReader reader;
    private final Clock clock;

    WhitelistTopic(ConsumerFactory<?, ?> consumers, JsonMapper jsonMapper, Clock clock) {
        this.consumers = consumers;
        this.reader = new WhitelistReader(jsonMapper);
        this.clock = clock;
    }

    @Override
    public Set<WhitelistEntryId> approvals() {
        // A match's messages are on one partition, so they were read in the order they were written.
        Map<String, ConsumerRecord<String, byte[]>> latestStates = messages().stream()
                .collect(Collectors.toMap(ConsumerRecord::key, Function.identity(), (earlier, later) -> later));
        return latestStates.values().stream().map(state -> reader.readApprovedEntry(state.value()))
                .flatMap(Optional::stream).collect(Collectors.toUnmodifiableSet());
    }

    private List<ConsumerRecord<String, byte[]>> messages() {
        Instant deadline = clock.instant().plus(READ_TIMEOUT);
        List<ConsumerRecord<String, byte[]>> messages = new ArrayList<>();
        try (Consumer<String, byte[]> consumer = consumer()) {
            List<TopicPartition> partitions = consumer.partitionsFor(TOPIC, READ_TIMEOUT).stream()
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> ends = consumer.endOffsets(partitions, READ_TIMEOUT);
            while (isBehind(consumer, ends)) {
                if (clock.instant().isAfter(deadline)) {
                    throw new IllegalStateException("The whitelist topic could not be read within " + READ_TIMEOUT);
                }
                consumer.poll(POLL).forEach(messages::add);
            }
        }
        return messages;
    }

    private static boolean isBehind(Consumer<?, ?> consumer, Map<TopicPartition, Long> ends) {
        return ends.entrySet().stream().anyMatch(end -> consumer.position(end.getKey()) < end.getValue());
    }

    @SuppressWarnings("unchecked") // the deserializers set here decide the types, whatever the factory was made for
    private Consumer<String, byte[]> consumer() {
        Properties settings = new Properties();
        settings.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        settings.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        settings.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, Boolean.toString(false));
        return (Consumer<String, byte[]>) consumers.createConsumer(GROUP, GROUP, null, settings);
    }
}
