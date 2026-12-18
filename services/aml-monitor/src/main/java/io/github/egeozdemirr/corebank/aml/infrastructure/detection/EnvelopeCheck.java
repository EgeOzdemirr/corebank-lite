package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.apache.kafka.streams.processor.api.RecordMetadata;

/** Checks each message's envelope against its topic (needs the record's topic, hence a processor). */
final class EnvelopeCheck implements FixedKeyProcessor<String, byte[], CheckedEvent> {

    private final EventEnvelopeReader reader;
    private FixedKeyProcessorContext<String, CheckedEvent> context;

    EnvelopeCheck(EventEnvelopeReader reader) {
        this.reader = reader;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, CheckedEvent> context) {
        this.context = context;
    }

    @Override
    public void process(FixedKeyRecord<String, byte[]> record) {
        String topic = context.recordMetadata().map(RecordMetadata::topic).orElse("");
        CheckedEvent checked;
        try {
            checked = new CheckedEvent.Accepted(reader.read(topic, record.value()));
        } catch (InvalidEventException invalid) {
            checked = new CheckedEvent.Refused(record.value(), invalid.errorType(), invalid.getMessage());
        }
        context.forward(record.withValue(checked));
    }
}
