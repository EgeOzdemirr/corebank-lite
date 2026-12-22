package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;

/**
 * Turns an alert into its event, keyed by the account, with the event id header the consumers log (ADR-0010). The
 * triggering event's headers are not carried over: the alert is a new event of its own.
 *
 * @param <A> the kind of alert: a rule's, or a sanctions alert with its match
 */
final class AlertPublication<A> implements FixedKeyProcessor<String, A, byte[]> {

    private final Function<A, EventId> eventIds;
    private final Function<A, byte[]> messages;
    private FixedKeyProcessorContext<String, byte[]> context;

    AlertPublication(Function<A, EventId> eventIds, Function<A, byte[]> messages) {
        this.eventIds = eventIds;
        this.messages = messages;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, byte[]> context) {
        this.context = context;
    }

    @Override
    public void process(FixedKeyRecord<String, A> record) {
        A alert = record.value();
        RecordHeaders headers = new RecordHeaders();
        headers.add(DeadLetters.EVENT_ID_HEADER, eventIds.apply(alert).toString().getBytes(StandardCharsets.UTF_8));
        context.forward(record.withValue(messages.apply(alert)).withHeaders(headers));
    }
}
