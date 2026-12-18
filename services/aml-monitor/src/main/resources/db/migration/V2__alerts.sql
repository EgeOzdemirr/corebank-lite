-- Raised alerts (ADR-0010, ADR-0028), written by the alert store from banking.aml.alerts.v1. Identifiers, amounts and
-- the score only: no name or IBAN. Every table is append-only; an alert is never changed or removed here (cases, which
-- record what analysts decide, arrive later in tables of their own).

-- Event ids the alert store has handled. Marked in the transaction that stores the alert, so a redelivered event is
-- recognised and skipped.
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);

-- One row per alert. The id comes from the rule version, the account and the window, so the same match raised twice
-- is one row. The rule version must be registered with the parameter digest the alert names.
CREATE TABLE aml_alert (
    alert_id           UUID          PRIMARY KEY,
    raised_by_event_id UUID          NOT NULL UNIQUE,
    rule_id            TEXT          NOT NULL,
    rule_version       INTEGER       NOT NULL,
    parameter_digest   CHAR(64)      NOT NULL CHECK (parameter_digest ~ '^[0-9a-f]{64}$'),
    account_id         UUID          NOT NULL,
    window_from        TIMESTAMPTZ   NOT NULL,
    window_until       TIMESTAMPTZ   NOT NULL CHECK (window_until >= window_from),
    transfer_count     INTEGER       NOT NULL CHECK (transfer_count >= 0),
    total_amount       NUMERIC(19, 2) NOT NULL CHECK (total_amount >= 0),
    threshold_amount   NUMERIC(19, 2) NOT NULL CHECK (threshold_amount >= 0),
    currency           CHAR(3)       NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    score              NUMERIC(8, 2) NOT NULL CHECK (score > 0),
    detected_at        TIMESTAMPTZ   NOT NULL,
    recorded_at        TIMESTAMPTZ   NOT NULL,
    CONSTRAINT aml_alert_rule_version_fk FOREIGN KEY (rule_id, rule_version) REFERENCES rule_version (rule_id, version)
);

CREATE INDEX aml_alert_account_ix ON aml_alert (account_id, detected_at);

-- The events that triggered an alert and the transfers among them, each in event-time order.
CREATE TABLE aml_alert_trigger (
    alert_id UUID    NOT NULL REFERENCES aml_alert (alert_id),
    position INTEGER NOT NULL CHECK (position >= 0),
    event_id UUID    NOT NULL,
    PRIMARY KEY (alert_id, position),
    CONSTRAINT aml_alert_trigger_once_uk UNIQUE (alert_id, event_id)
);

CREATE TABLE aml_alert_transfer (
    alert_id    UUID    NOT NULL REFERENCES aml_alert (alert_id),
    position    INTEGER NOT NULL CHECK (position >= 0),
    transfer_id UUID    NOT NULL,
    PRIMARY KEY (alert_id, position),
    CONSTRAINT aml_alert_transfer_once_uk UNIQUE (alert_id, transfer_id)
);

CREATE INDEX aml_alert_transfer_ix ON aml_alert_transfer (transfer_id);

CREATE FUNCTION aml_alert_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_alert_append_only_tg BEFORE UPDATE OR DELETE ON aml_alert
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_no_truncate_tg BEFORE TRUNCATE ON aml_alert
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_trigger_append_only_tg BEFORE UPDATE OR DELETE ON aml_alert_trigger
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_trigger_no_truncate_tg BEFORE TRUNCATE ON aml_alert_trigger
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_transfer_append_only_tg BEFORE UPDATE OR DELETE ON aml_alert_transfer
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_transfer_no_truncate_tg BEFORE TRUNCATE ON aml_alert_transfer
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
