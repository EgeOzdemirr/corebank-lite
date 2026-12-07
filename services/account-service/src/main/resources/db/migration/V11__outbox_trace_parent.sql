-- W3C traceparent of the work that wrote an outbox event (ADR-0019): the relay sends it as the Kafka header traceparent,
-- so consumers continue the trace of the request. Null for events written before tracing or outside a trace.
ALTER TABLE outbox_event ADD COLUMN trace_parent VARCHAR(55);
