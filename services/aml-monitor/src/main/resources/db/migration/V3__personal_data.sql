-- Personal data in transaction monitoring (ADR-0030). Names and IBANs are stored only encrypted with AML_PII_KEYS
-- (libs/crypto, AES-256-GCM bound to table, column and transfer id) and IBANs are searched only by their HMAC-SHA256
-- under AML_IBAN_INDEX_KEY. Rows are found by transfer id only.

-- The parties of every posted transfer, held for a short time (corebank.aml.parties.hold) so that the parties of the
-- transfers an alert names can be kept; the hold job releases every row older than the hold, alerted or not.
CREATE TABLE held_transfer_party (
    transfer_id      UUID        PRIMARY KEY,
    occurred_at      TIMESTAMPTZ NOT NULL,
    recorded_at      TIMESTAMPTZ NOT NULL,
    source_iban_hash BYTEA       NOT NULL CHECK (octet_length(source_iban_hash) = 32),
    target_iban_hash BYTEA       NOT NULL CHECK (octet_length(target_iban_hash) = 32),
    source_iban      BYTEA       NOT NULL,
    target_iban      BYTEA       NOT NULL,
    beneficiary_name BYTEA       NOT NULL
);

CREATE INDEX held_transfer_party_recorded_ix ON held_transfer_party (recorded_at);

-- The parties of the transfers alerts name. A row is never deleted, because the case record outlives the personal
-- data: when the erase-after time a closed case sets has come, the personal fields are erased in place. A row is whole
-- or holds no personal field at all; the check refuses anything half erased.
CREATE TABLE aml_alert_party (
    transfer_id      UUID        PRIMARY KEY,
    state            TEXT        NOT NULL CHECK (state IN ('KEPT', 'ERASED', 'UNAVAILABLE')),
    source_iban_hash BYTEA       CHECK (octet_length(source_iban_hash) = 32),
    target_iban_hash BYTEA       CHECK (octet_length(target_iban_hash) = 32),
    source_iban      BYTEA,
    target_iban      BYTEA,
    beneficiary_name BYTEA,
    recorded_at      TIMESTAMPTZ NOT NULL,
    erase_after      TIMESTAMPTZ,
    erased_at        TIMESTAMPTZ,
    CONSTRAINT aml_alert_party_whole_ck CHECK (
        (state = 'KEPT'
            AND source_iban_hash IS NOT NULL AND target_iban_hash IS NOT NULL AND source_iban IS NOT NULL
            AND target_iban IS NOT NULL AND beneficiary_name IS NOT NULL AND erased_at IS NULL)
        OR (state IN ('ERASED', 'UNAVAILABLE')
            AND source_iban_hash IS NULL AND target_iban_hash IS NULL AND source_iban IS NULL
            AND target_iban IS NULL AND beneficiary_name IS NULL)),
    CONSTRAINT aml_alert_party_erased_ck CHECK ((state = 'ERASED') = (erased_at IS NOT NULL)),
    CONSTRAINT aml_alert_party_erase_after_ck CHECK (state <> 'ERASED' OR erase_after IS NOT NULL)
);

CREATE INDEX aml_alert_party_source_iban_ix ON aml_alert_party (source_iban_hash);
CREATE INDEX aml_alert_party_target_iban_ix ON aml_alert_party (target_iban_hash);
CREATE INDEX aml_alert_party_erase_after_ix ON aml_alert_party (erase_after) WHERE state = 'KEPT';

-- Only three changes are allowed: parties that were unavailable arrive (UNAVAILABLE -> KEPT), kept parties are erased
-- once due (KEPT -> ERASED), and the erase-after time is set or moved later. Nothing is deleted.
CREATE FUNCTION aml_alert_party_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'aml_alert_party rows are never removed; % is not allowed', TG_OP;
    END IF;
    IF NEW.transfer_id <> OLD.transfer_id OR NEW.recorded_at <> OLD.recorded_at THEN
        RAISE EXCEPTION 'an aml_alert_party row keeps its transfer and its recording time';
    END IF;
    IF OLD.erase_after IS NOT NULL AND (NEW.erase_after IS NULL OR NEW.erase_after < OLD.erase_after) THEN
        RAISE EXCEPTION 'the erase-after time of aml_alert_party may only be set or moved later';
    END IF;
    IF OLD.state = NEW.state THEN
        IF ROW(NEW.source_iban_hash, NEW.target_iban_hash, NEW.source_iban, NEW.target_iban, NEW.beneficiary_name,
               NEW.erased_at)
           IS DISTINCT FROM ROW(OLD.source_iban_hash, OLD.target_iban_hash, OLD.source_iban, OLD.target_iban,
               OLD.beneficiary_name, OLD.erased_at) THEN
            RAISE EXCEPTION 'the parties in aml_alert_party are kept as they were stored';
        END IF;
        RETURN NEW;
    END IF;
    IF (OLD.state, NEW.state) NOT IN (('UNAVAILABLE', 'KEPT'), ('KEPT', 'ERASED')) THEN
        RAISE EXCEPTION 'aml_alert_party cannot go from % to %', OLD.state, NEW.state;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_alert_party_change_tg BEFORE UPDATE OR DELETE ON aml_alert_party
    FOR EACH ROW EXECUTE FUNCTION aml_alert_party_change_is_allowed();
CREATE TRIGGER aml_alert_party_no_truncate_tg BEFORE TRUNCATE ON aml_alert_party
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

-- ShedLock (ADR-0008): the hold and retention jobs run once per cluster. Times come from the database clock.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
