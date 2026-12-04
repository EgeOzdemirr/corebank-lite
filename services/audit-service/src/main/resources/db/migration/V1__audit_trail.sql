-- Audit trail (ADR-0010, ADR-0011): every published event once, in one hash chain.

-- Event ids this consumer has handled. Marked in the transaction that records the event, so a redelivered event is
-- recognised and skipped.
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);

-- One row per event. The payload is the message text exactly as published (TEXT, not JSONB: JSONB would reorder keys
-- and change the characters the hash was computed over). record_hash covers every other column and previous_hash.
CREATE TABLE audit_record (
    sequence_number BIGINT PRIMARY KEY CHECK (sequence_number > 0),
    event_id        UUID        NOT NULL,
    event_type      TEXT        NOT NULL,
    schema_version  INTEGER     NOT NULL CHECK (schema_version > 0),
    topic           TEXT        NOT NULL,
    occurred_at     TIMESTAMPTZ NOT NULL,
    correlation_id  TEXT        NOT NULL,
    actor_user_id   TEXT        NOT NULL,
    payload         TEXT        NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL,
    previous_hash   CHAR(64)    NOT NULL CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    record_hash     CHAR(64)    NOT NULL CHECK (record_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT audit_record_event_uk UNIQUE (event_id)
);

CREATE INDEX audit_record_correlation_ix ON audit_record (correlation_id);

-- The last record of the chain. Appends lock this single row, so they take turns and the chain never forks. Kept
-- apart from the records so that removing records from the end of the chain is detected (HEAD_MISMATCH).
CREATE TABLE audit_chain_head (
    id                   BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (id),
    last_sequence_number BIGINT      NOT NULL CHECK (last_sequence_number >= 0),
    last_hash            CHAR(64)    NOT NULL CHECK (last_hash ~ '^[0-9a-f]{64}$'),
    updated_at           TIMESTAMPTZ NOT NULL
);

INSERT INTO audit_chain_head (id, last_sequence_number, last_hash, updated_at)
VALUES (TRUE, 0, repeat('0', 64), now());

-- The trail is append-only: records are never changed or removed, not even by the service itself.
CREATE FUNCTION audit_record_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_record is append-only; % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_record_append_only_tg
    BEFORE UPDATE OR DELETE ON audit_record
    FOR EACH ROW EXECUTE FUNCTION audit_record_is_append_only();

-- Row-level triggers do not fire for TRUNCATE; a statement-level trigger closes that gap.
CREATE TRIGGER audit_record_no_truncate_tg
    BEFORE TRUNCATE ON audit_record
    FOR EACH STATEMENT EXECUTE FUNCTION audit_record_is_append_only();

-- The head only moves forward, one record at a time, and is never removed.
CREATE FUNCTION audit_chain_head_moves_forward() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'audit_chain_head cannot be removed; % is not allowed', TG_OP;
    END IF;
    IF NEW.last_sequence_number <> OLD.last_sequence_number + 1 THEN
        RAISE EXCEPTION 'audit_chain_head moves forward one record at a time (from % to %)',
            OLD.last_sequence_number, NEW.last_sequence_number;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_chain_head_forward_tg
    BEFORE UPDATE OR DELETE ON audit_chain_head
    FOR EACH ROW EXECUTE FUNCTION audit_chain_head_moves_forward();

CREATE TRIGGER audit_chain_head_no_truncate_tg
    BEFORE TRUNCATE ON audit_chain_head
    FOR EACH STATEMENT EXECUTE FUNCTION audit_chain_head_moves_forward();
