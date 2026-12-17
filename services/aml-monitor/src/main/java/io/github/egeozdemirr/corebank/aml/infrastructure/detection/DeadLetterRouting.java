package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.micrometer.core.instrument.Counter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.apache.kafka.streams.processor.api.RecordMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.KafkaHeaders;

/**
 * Prepares a refused message for the dead-letter topic as the listeners' recoverer does (ADR-0010): key, value and
 * headers unchanged, plus Spring Kafka's headers naming the original topic, partition and offset and the error, so the
 * same reprocessing steps apply. Each one is counted in {@code corebank.consumer.dead.lettered}, which the alarm
 * {@code CorebankEventDeadLettered} watches, and logged in one ERROR line of event id, topic and error type.
 *
 * <p>The line and the count come when the message is handed to Kafka Streams, before the transaction that writes it
 * commits (exactly once, ADR-0028). If that transaction aborts, the message is processed again and both come twice;
 * the dead-letter topic still holds it once.
 */
final class DeadLetterRouting implements FixedKeyProcessor<String, CheckedEvent.Refused, byte[]> {

    static final String EVENT_ID_HEADER = "eventId";
    static final String UNKNOWN = "unknown";
    private static final Logger LOG = LoggerFactory.getLogger(DeadLetterRouting.class);

    private final Counter deadLettered;
    private FixedKeyProcessorContext<String, byte[]> context;

    DeadLetterRouting(Counter deadLettered) {
        this.deadLettered = deadLettered;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, byte[]> context) {
        this.context = context;
    }

    @Override
    public void process(FixedKeyRecord<String, CheckedEvent.Refused> record) {
        RecordMetadata source = context.recordMetadata().orElseThrow();
        CheckedEvent.Refused refused = record.value();
        Headers headers = new RecordHeaders(record.headers().toArray())
                .add(KafkaHeaders.DLT_ORIGINAL_TOPIC, utf8(source.topic()))
                .add(KafkaHeaders.DLT_ORIGINAL_PARTITION, ByteBuffer.allocate(Integer.BYTES)
                        .putInt(source.partition()).array())
                .add(KafkaHeaders.DLT_ORIGINAL_OFFSET, ByteBuffer.allocate(Long.BYTES).putLong(source.offset()).array())
                .add(KafkaHeaders.DLT_EXCEPTION_FQCN, utf8(InvalidEventException.class.getName()))
                .add(KafkaHeaders.DLT_EXCEPTION_MESSAGE, utf8(refused.reason()));
        deadLettered.increment();
        LOG.error("Event sent to the dead-letter topic; it is not monitored until it is reprocessed: "
                + "eventId={} topic={} errorType={}", eventId(record.headers()), source.topic(), refused.errorType());
        context.forward(record.withValue(refused.message()).withHeaders(headers));
    }

    /**
     * The event id from the header the outbox relays set. The header is producer input: it is logged only if it is a
     * UUID, so a malformed header cannot smuggle message content into the log.
     */
    static String eventId(Headers headers) {
        Header header = headers.lastHeader(EVENT_ID_HEADER);
        if (header == null || header.value() == null) {
            return UNKNOWN;
        }
        try {
            return UUID.fromString(new String(header.value(), StandardCharsets.UTF_8)).toString();
        } catch (IllegalArgumentException notAnId) {
            return UNKNOWN;
        }
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
