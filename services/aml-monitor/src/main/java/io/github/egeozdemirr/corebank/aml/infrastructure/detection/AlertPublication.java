package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;

/**
 * Turns an alert into its event, keyed by the account, with the event id header the consumers log (ADR-0010). The
 * triggering event's headers are not carried over: the alert is a new event of its own.
 */
final class AlertPublication implements FixedKeyProcessor<String, Alert, byte[]> {

    private final AlertMessages messages;
    private FixedKeyProcessorContext<String, byte[]> context;

    AlertPublication(AlertMessages messages) {
        this.messages = messages;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, byte[]> context) {
        this.context = context;
    }

    @Override
    public void process(FixedKeyRecord<String, Alert> record) {
        Alert alert = record.value();
        RecordHeaders headers = new RecordHeaders();
        headers.add(DeadLetters.EVENT_ID_HEADER,
                AlertMessages.eventIdOf(alert).toString().getBytes(StandardCharsets.UTF_8));
        context.forward(record.withValue(messages.write(alert)).withHeaders(headers));
    }
}
