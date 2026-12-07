package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The W3C {@code traceparent} of the work writing an outbox event (ADR-0019). Stored with the event, it lets the relay,
 * which runs later in its own trace, hand the event to Kafka under the trace of the request that caused it.
 */
@Component
class CurrentTraceParent {

    static final String TRACEPARENT = "traceparent";

    private final Tracer tracer;
    private final Propagator propagator;

    CurrentTraceParent(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /** Empty outside a trace, for instance when tracing is off. */
    Optional<String> value() {
        Span current = tracer.currentSpan();
        if (current == null) {
            return Optional.empty();
        }
        TraceParentCarrier carrier = new TraceParentCarrier();
        propagator.inject(current.context(), carrier, TraceParentCarrier::set);
        return Optional.ofNullable(carrier.traceParent);
    }

    /** Keeps only the {@code traceparent} field; other propagation fields are not stored with the event. */
    private static final class TraceParentCarrier {

        private String traceParent;

        void set(String field, String fieldValue) {
            if (TRACEPARENT.equals(field)) {
                traceParent = fieldValue;
            }
        }
    }
}
