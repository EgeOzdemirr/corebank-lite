-- What the controls over events test (ADR-0033): who decided what, by ids and codes, as the events said it. No amount,
-- IBAN, name or free text. An event is stored once, by its id, in the transaction that moves the position in its topic
-- (ADR-0010).
CREATE TABLE tested_transfer_decision (
    event_id     UUID         PRIMARY KEY,
    kind         VARCHAR(16)  NOT NULL CHECK (kind IN ('TRANSFER', 'REVERSAL')),
    -- The transfer, or the reversal.
    decision_id  UUID         NOT NULL,
    happened_at  TIMESTAMPTZ  NOT NULL,
    requested_by VARCHAR(255) NOT NULL,
    -- Null if nobody checked it.
    checked_by   VARCHAR(255)
);

CREATE TABLE tested_case_step (
    event_id    UUID         PRIMARY KEY,
    case_id     UUID         NOT NULL,
    step_number INTEGER      NOT NULL CHECK (step_number > 0),
    action      VARCHAR(32)  NOT NULL,
    happened_at TIMESTAMPTZ  NOT NULL,
    actor       VARCHAR(255) NOT NULL,
    assigned_to VARCHAR(255),
    proposed_by VARCHAR(255),
    closed_by   VARCHAR(255),
    -- What the case concluded: how long its records are kept depends on it, and an event is read only once.
    outcome     VARCHAR(32) CHECK (outcome IN ('FALSE_POSITIVE', 'TRUE_POSITIVE_NO_REPORT', 'STR_DRAFTED')),
    reason_code VARCHAR(64)
);

-- Events of the population that no test could look at: each is a finding, never left out.
CREATE TABLE untested_events (
    source       VARCHAR(16)  NOT NULL,
    topic        VARCHAR(249) NOT NULL,
    partition    INTEGER      NOT NULL CHECK (partition >= 0),
    first_offset BIGINT       NOT NULL CHECK (first_offset >= 0),
    last_offset  BIGINT       NOT NULL CHECK (last_offset >= first_offset),
    -- When the last of them, or the event after it, was recorded; a topic that was created again counts from zero again.
    recorded_at  TIMESTAMPTZ  NOT NULL,
    cause        VARCHAR(16)  NOT NULL CHECK (cause IN ('NOT_READABLE', 'DELETED_UNREAD')),
    PRIMARY KEY (topic, partition, first_offset, recorded_at)
);

-- How far each partition was read. The only table here that changes: it is no evidence, it finds what was skipped.
CREATE TABLE event_position (
    topic       VARCHAR(249) NOT NULL,
    partition   INTEGER      NOT NULL,
    next_offset BIGINT       NOT NULL CHECK (next_offset > 0),
    PRIMARY KEY (topic, partition)
);

CREATE TRIGGER tested_transfer_decision_append_only_tg BEFORE UPDATE OR DELETE ON tested_transfer_decision
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER tested_transfer_decision_no_truncate_tg BEFORE TRUNCATE ON tested_transfer_decision
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER tested_case_step_append_only_tg BEFORE UPDATE OR DELETE ON tested_case_step
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER tested_case_step_no_truncate_tg BEFORE TRUNCATE ON tested_case_step
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER untested_events_append_only_tg BEFORE UPDATE OR DELETE ON untested_events
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER untested_events_no_truncate_tg BEFORE TRUNCATE ON untested_events
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
