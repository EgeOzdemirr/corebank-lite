package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.GroupProgress;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.PartitionProgress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Properties;
import java.util.stream.Stream;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.stereotype.Component;

/**
 * How far the alert store has come. Offsets alone do not say it: detection writes alerts in transactions, and Kafka
 * puts a marker behind each one that takes an offset but is no alert. The store commits the offset after the last
 * alert, so a partition it has finished would look one short of its end for as long as no other alert follows. Where
 * something seems to wait, this looks for the first alert from there on. An alert holds ids only, no name or IBAN.
 */
@Component
class AlertStoreProgress {

    private static final String CLIENT = "-waiting";
    private static final Duration POLL = Duration.ofMillis(500);
    private static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(10);

    private final GroupProgress groupProgress;
    private final ConsumerFactory<?, ?> consumers;
    private final String group;

    AlertStoreProgress(GroupProgress groupProgress, ConsumerFactory<?, ?> consumers,
                       @Value("${spring.kafka.consumer.group-id}") String group) {
        this.groupProgress = groupProgress;
        this.consumers = consumers;
        this.group = group;
    }

    List<PartitionProgress> read() {
        List<PartitionProgress> committed = groupProgress.read(group, List.of(AlertListener.TOPIC));
        List<PartitionProgress> behind = committed.stream().filter(PartitionProgress::isBehind).toList();
        if (behind.isEmpty()) {
            return committed;
        }
        return Stream.concat(committed.stream().filter(progress -> !progress.isBehind()),
                skipMarkers(behind).stream()).toList();
    }

    private List<PartitionProgress> skipMarkers(List<PartitionProgress> behind) {
        try (Consumer<?, ?> consumer = consumer()) {
            consumer.assign(behind.stream().map(PartitionProgress::partition).toList());
            behind.forEach(progress -> consumer.seek(progress.partition(), progress.processedUpTo()));
            return lookForAlerts(consumer, behind);
        }
    }

    private static List<PartitionProgress> lookForAlerts(Consumer<?, ?> consumer, List<PartitionProgress> behind) {
        List<PartitionProgress> open = new ArrayList<>(behind);
        List<PartitionProgress> answered = new ArrayList<>();
        long started = System.nanoTime();
        while (!open.isEmpty()) {
            if (System.nanoTime() - started > ANSWER_TIMEOUT.toNanos()) {
                throw new IllegalStateException("Kafka did not show in time whether alerts wait for the alert store");
            }
            ConsumerRecords<?, ?> alerts = consumer.poll(POLL);
            for (PartitionProgress progress : List.copyOf(open)) {
                firstWaiting(consumer, alerts, progress).ifPresent(offset -> {
                    answered.add(progress.withProcessedUpTo(offset));
                    open.remove(progress);
                });
            }
        }
        return answered;
    }

    /** The first alert's offset, the end if there was none up to it, or nothing as long as that is not known. */
    private static OptionalLong firstWaiting(Consumer<?, ?> consumer, ConsumerRecords<?, ?> alerts,
                                             PartitionProgress progress) {
        List<? extends ConsumerRecord<?, ?>> waiting = alerts.records(progress.partition());
        if (waiting.isEmpty()) {
            boolean readToTheEnd = consumer.position(progress.partition(), ANSWER_TIMEOUT) >= progress.end();
            return readToTheEnd ? OptionalLong.of(progress.end()) : OptionalLong.empty();
        }
        return OptionalLong.of(Math.min(waiting.getFirst().offset(), progress.end()));
    }

    /** With the alert store's own settings, so it sees the same alerts; it neither joins the group nor commits. */
    private Consumer<?, ?> consumer() {
        Properties settings = new Properties();
        settings.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, Boolean.toString(false));
        return consumers.createConsumer(group, group, CLIENT, settings);
    }
}
