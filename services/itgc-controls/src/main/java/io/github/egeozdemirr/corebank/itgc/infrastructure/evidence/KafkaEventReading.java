package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.itgc.application.EventReading;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.AuthorizationException;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.stereotype.Component;

/**
 * Compares, for every partition, the end of the topic with what the listener's group has committed, which it does only
 * after the events are stored. It joins no group and reads no event: it asks Kafka for offsets.
 */
@Component
class KafkaEventReading implements EventReading {

    private static final String CLIENT_ID_SUFFIX = "-progress";
    private static final Duration BETWEEN_LOOKS = Duration.ofMillis(500);

    private final ConsumerFactory<?, ?> consumers;
    private final EvidenceReaders readers;
    private final RetryTemplate looks;

    KafkaEventReading(ConsumerFactory<?, ?> consumers, EvidenceReaders readers, EvidenceProperties properties) {
        this.consumers = consumers;
        this.readers = readers;
        this.looks = new RetryTemplate(RetryPolicy.builder().maxRetries(Long.MAX_VALUE).delay(BETWEEN_LOOKS)
                .timeout(properties.readWithin()).includes(NotReadYetException.class).build());
    }

    @Override
    public void requireReadToTheEnd(EventSource source) {
        try (Consumer<?, ?> kafka = consumers.createConsumer(null, CLIENT_ID_SUFFIX)) {
            Map<TopicPartition, Long> ends = kafka.endOffsets(partitionsOf(source, kafka));
            looks.execute(() -> requireRead(ends, kafka));
        } catch (RetryException lastLook) {
            throw new SourceUnavailableException(reasonFor(lastLook.getCause()), lastLook);
        } catch (KafkaException failure) {
            throw new SourceUnavailableException(reasonFor(failure), failure);
        }
    }

    private List<TopicPartition> partitionsOf(EventSource source, Consumer<?, ?> kafka) {
        return readers.topicsOf(source).stream().flatMap(topic -> Optional.ofNullable(kafka.partitionsFor(topic))
                .filter(partitions -> !partitions.isEmpty())
                .orElseThrow(() -> new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER)).stream()
                .map(partition -> new TopicPartition(topic, partition.partition()))).toList();
    }

    /** A partition whose events Kafka has all deleted unread stays unread: its end is not where a new topic begins. */
    private static boolean requireRead(Map<TopicPartition, Long> ends, Consumer<?, ?> kafka) {
        Map<TopicPartition, OffsetAndMetadata> committed = kafka.committed(ends.keySet());
        ends.forEach((partition, end) -> {
            OffsetAndMetadata read = committed.get(partition);
            if ((read == null ? 0 : read.offset()) < end) {
                throw new NotReadYetException();
            }
        });
        return true;
    }

    private static UnavailableReason reasonFor(Throwable failure) {
        return switch (failure) {
            case NotReadYetException behind -> UnavailableReason.EVENTS_NOT_READ;
            case AuthenticationException noLogin -> UnavailableReason.ACCESS_REFUSED;
            case AuthorizationException noRight -> UnavailableReason.ACCESS_REFUSED;
            case KafkaException unreachable -> UnavailableReason.NO_ANSWER;
            default -> UnavailableReason.UNEXPECTED_ANSWER;
        };
    }

    /** Asks for another look. */
    private static final class NotReadYetException extends RuntimeException {

        private static final long serialVersionUID = 1L;
    }
}
