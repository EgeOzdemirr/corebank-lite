-- The sanctions whitelist (ADR-0031): false matches of one account and one listed entry that an analyst proposed and
-- another person, a supervisor, approved. An entry points at the alert the analyst examined and keeps a digest of what
-- the list said about the listed entry then. The analyst's note may describe a person: it is stored only encrypted
-- with AML_PII_KEYS (ADR-0030, bound to table, column and entry id), and erased in place when its time is up. The
-- decision itself is never deleted.
CREATE TABLE sanctions_whitelist (
    entry_id          UUID        PRIMARY KEY,
    account_id        UUID        NOT NULL,
    list_source       TEXT        NOT NULL,
    list_entry_id     TEXT        NOT NULL,
    list_version_id   UUID        NOT NULL,
    list_entry_digest TEXT        NOT NULL CHECK (list_entry_digest ~ '^[0-9a-f]{64}$'),
    alert_id          UUID        NOT NULL REFERENCES aml_alert_sanctions_match (alert_id),
    reason_code       TEXT        NOT NULL CHECK (reason_code IN ('DIFFERENT_NAME', 'DIFFERENT_BIRTH_DATE',
                                      'DIFFERENT_NATIONALITY', 'DIFFERENT_IDENTITY_DOCUMENT', 'DIFFERENT_PARTY_TYPE')),
    note              BYTEA,
    note_erased_at    TIMESTAMPTZ,
    validity_days     INTEGER     NOT NULL CHECK (validity_days > 0),
    status            TEXT        NOT NULL CHECK (status IN ('PROPOSED', 'APPROVED', 'REJECTED', 'REVOKED')),
    proposed_by       TEXT        NOT NULL,
    proposed_at       TIMESTAMPTZ NOT NULL,
    decided_by        TEXT,
    decided_at        TIMESTAMPTZ,
    revoked_by        TEXT,
    revoked_at        TIMESTAMPTZ,
    ends_at           TIMESTAMPTZ,
    CONSTRAINT sanctions_whitelist_entry_fk FOREIGN KEY (list_version_id, list_entry_id)
        REFERENCES sanctions_list_entry (version_id, entry_id),
    CONSTRAINT sanctions_whitelist_decided_ck CHECK (
        (status = 'PROPOSED') = (decided_by IS NULL)
        AND (decided_by IS NULL) = (decided_at IS NULL) AND (decided_by IS NULL) = (ends_at IS NULL)),
    CONSTRAINT sanctions_whitelist_revoked_ck CHECK (
        (status = 'REVOKED') = (revoked_by IS NOT NULL) AND (revoked_by IS NULL) = (revoked_at IS NULL)),
    -- Maker-checker (K15), enforced here too.
    CONSTRAINT sanctions_whitelist_four_eyes_ck CHECK (decided_by <> proposed_by),
    CONSTRAINT sanctions_whitelist_note_ck CHECK ((note IS NULL) = (note_erased_at IS NOT NULL))
);

-- One proposal waits per match, whoever makes it and however many arrive at once.
CREATE UNIQUE INDEX sanctions_whitelist_proposed_uk ON sanctions_whitelist (account_id, list_source, list_entry_id)
    WHERE status = 'PROPOSED';
CREATE INDEX sanctions_whitelist_match_ix ON sanctions_whitelist (account_id, list_source, list_entry_id);
CREATE INDEX sanctions_whitelist_status_ix ON sanctions_whitelist (status, proposed_at, entry_id);
CREATE INDEX sanctions_whitelist_note_due_ix ON sanctions_whitelist (ends_at) WHERE note IS NOT NULL;

-- Allowed changes: a decision on a proposal, the revocation of an approved entry, and the erasure of a note.
CREATE FUNCTION sanctions_whitelist_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'sanctions_whitelist rows are never removed; % is not allowed', TG_OP;
    END IF;
    IF ROW(NEW.entry_id, NEW.account_id, NEW.list_source, NEW.list_entry_id, NEW.list_version_id,
           NEW.list_entry_digest, NEW.alert_id, NEW.reason_code, NEW.validity_days, NEW.proposed_by, NEW.proposed_at)
       IS DISTINCT FROM ROW(OLD.entry_id, OLD.account_id, OLD.list_source, OLD.list_entry_id, OLD.list_version_id,
           OLD.list_entry_digest, OLD.alert_id, OLD.reason_code, OLD.validity_days, OLD.proposed_by, OLD.proposed_at)
    THEN
        RAISE EXCEPTION 'a sanctions_whitelist proposal is kept as it was made';
    END IF;
    IF NEW.note IS DISTINCT FROM OLD.note AND NEW.note IS NOT NULL THEN
        RAISE EXCEPTION 'a sanctions_whitelist note may only be erased';
    END IF;
    IF OLD.note IS NULL AND NEW.note_erased_at IS DISTINCT FROM OLD.note_erased_at THEN
        RAISE EXCEPTION 'a sanctions_whitelist note is erased once';
    END IF;
    IF NEW.status = OLD.status THEN
        IF ROW(NEW.decided_by, NEW.decided_at, NEW.revoked_by, NEW.revoked_at, NEW.ends_at)
           IS DISTINCT FROM ROW(OLD.decided_by, OLD.decided_at, OLD.revoked_by, OLD.revoked_at, OLD.ends_at) THEN
            RAISE EXCEPTION 'a sanctions_whitelist decision is kept as it was made';
        END IF;
    ELSIF (OLD.status, NEW.status) NOT IN (('PROPOSED', 'APPROVED'), ('PROPOSED', 'REJECTED'),
                                           ('APPROVED', 'REVOKED')) THEN
        RAISE EXCEPTION 'sanctions_whitelist cannot go from % to %', OLD.status, NEW.status;
    ELSIF OLD.status = 'APPROVED'
        AND ROW(NEW.decided_by, NEW.decided_at) IS DISTINCT FROM ROW(OLD.decided_by, OLD.decided_at) THEN
        RAISE EXCEPTION 'a sanctions_whitelist revocation keeps the approval';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER sanctions_whitelist_change_tg BEFORE UPDATE OR DELETE ON sanctions_whitelist
    FOR EACH ROW EXECUTE FUNCTION sanctions_whitelist_change_is_allowed();
CREATE TRIGGER sanctions_whitelist_no_truncate_tg BEFORE TRUNCATE ON sanctions_whitelist
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

-- The transactional outbox (ADR-0007), as the outbox library expects it. The payload column is named for the services
-- that encrypt it; this service's events hold identifiers and codes only and are stored as they are. A whitelist
-- event's partition key is its grouping key (account/list/entry), which is longer than an id.
CREATE TABLE outbox_event (
    id                 UUID PRIMARY KEY,
    sequence_number    BIGINT GENERATED ALWAYS AS IDENTITY,
    aggregate_type     VARCHAR(64)  NOT NULL,
    aggregate_id       UUID         NOT NULL,
    event_type         VARCHAR(64)  NOT NULL,
    schema_version     INTEGER      NOT NULL,
    topic              VARCHAR(128) NOT NULL,
    partition_key      VARCHAR(128) NOT NULL,
    payload_ciphertext BYTEA        NOT NULL,
    occurred_at        TIMESTAMPTZ  NOT NULL,
    published_at       TIMESTAMPTZ,
    trace_parent       VARCHAR(55),
    CONSTRAINT outbox_event_sequence_number_uk UNIQUE (sequence_number)
);

CREATE INDEX outbox_event_unpublished_ix ON outbox_event (sequence_number) WHERE published_at IS NULL;
CREATE INDEX outbox_event_unpublished_key_ix ON outbox_event (partition_key, sequence_number)
    WHERE published_at IS NULL;
CREATE INDEX outbox_event_published_ix ON outbox_event (published_at) WHERE published_at IS NOT NULL;
