-- The audit viewer lists records newest first, optionally of one event type (ADR-0021). The primary key serves the
-- unfiltered list and the existing correlation index a correlation's few records; this serves the event type filter.
CREATE INDEX audit_record_event_type_ix ON audit_record (event_type, sequence_number DESC);
