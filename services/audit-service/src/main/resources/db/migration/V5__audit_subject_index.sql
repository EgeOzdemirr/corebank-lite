-- The index by subject (ADR-0039): which audit records are about an account, a transfer, a customer, an alert, a case
-- or a whitelist entry. The messages that say so are encrypted (ADR-0014), so without it no record could be found by
-- subject. It is not part of the hash chain: it is derived from the records and can be built again from them.

-- One row per time the index was built. A new generation is filled beside the active one, which goes on answering
-- searches until the new one is complete. Rows are kept: they say when and why the index was built again.
CREATE TABLE audit_subject_generation (
    generation      INTEGER PRIMARY KEY CHECK (generation > 0),
    reason          TEXT        NOT NULL
        CHECK (reason IN ('INITIAL', 'RULES_CHANGED', 'KEY_CHANGED', 'REBUILD_REQUESTED')),
    -- Which fields of which event name a subject; a changed rule is a new version and a new generation.
    rules_version   INTEGER     NOT NULL CHECK (rules_version > 0),
    -- The keyed hash of a fixed text: it tells whether AUDIT_SUBJECT_INDEX_KEY is still the key of this generation.
    key_check       BYTEA       NOT NULL CHECK (octet_length(key_check) = 32),
    -- The value of the setting corebank.audit.subject-index.rebuild this generation answers to.
    rebuild_request INTEGER     NOT NULL CHECK (rebuild_request >= 0),
    -- The chain's last record when the generation started. Records up to it are filled in; later ones are indexed in
    -- the transaction that appends them.
    backfill_up_to  BIGINT      NOT NULL CHECK (backfill_up_to >= 0),
    filled_up_to    BIGINT      NOT NULL CHECK (filled_up_to BETWEEN 0 AND backfill_up_to),
    started_at      TIMESTAMPTZ NOT NULL,
    activated_at    TIMESTAMPTZ,
    retired_at      TIMESTAMPTZ,
    CHECK (activated_at IS NULL OR filled_up_to = backfill_up_to)
);

-- At most one generation answers searches and at most one is being filled.
CREATE UNIQUE INDEX audit_subject_generation_active_ux ON audit_subject_generation ((TRUE))
    WHERE activated_at IS NOT NULL AND retired_at IS NULL;
CREATE UNIQUE INDEX audit_subject_generation_filling_ux ON audit_subject_generation ((TRUE))
    WHERE activated_at IS NULL AND retired_at IS NULL;

-- A subject is kept only as a keyed hash of its type and id: whoever reads this table alone cannot tell which customer
-- has a case, which the encrypted messages do not tell either. No foreign key to audit_record: that a record is gone is
-- for a check against the chain to find, and the two tables must be able to disagree for that.
CREATE TABLE audit_record_subject (
    generation      INTEGER NOT NULL REFERENCES audit_subject_generation,
    subject_tag     BYTEA   NOT NULL CHECK (octet_length(subject_tag) = 32),
    sequence_number BIGINT  NOT NULL,
    PRIMARY KEY (generation, subject_tag, sequence_number)
);

-- Records whose subjects are not, or not all, known. A search has to say how many there are, or it would claim to be
-- complete.
CREATE TABLE audit_record_unindexed (
    generation      INTEGER NOT NULL REFERENCES audit_subject_generation,
    sequence_number BIGINT  NOT NULL,
    reason          TEXT    NOT NULL CHECK (reason IN ('UNREADABLE', 'UNKNOWN_EVENT_TYPE', 'INVALID_ID')),
    PRIMARY KEY (generation, sequence_number)
);

-- A row that disappears from the index hides a record from a search, so rows are never changed, and removed only
-- together with a generation that no longer answers searches.
CREATE FUNCTION audit_subject_index_is_append_only() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' AND EXISTS (SELECT 1 FROM audit_subject_generation
                                     WHERE generation = OLD.generation AND retired_at IS NOT NULL) THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION '% is append-only until its generation is retired; % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_record_subject_append_only_tg
    BEFORE UPDATE OR DELETE ON audit_record_subject
    FOR EACH ROW EXECUTE FUNCTION audit_subject_index_is_append_only();

CREATE TRIGGER audit_record_subject_no_truncate_tg
    BEFORE TRUNCATE ON audit_record_subject
    FOR EACH STATEMENT EXECUTE FUNCTION audit_subject_index_is_append_only();

CREATE TRIGGER audit_record_unindexed_append_only_tg
    BEFORE UPDATE OR DELETE ON audit_record_unindexed
    FOR EACH ROW EXECUTE FUNCTION audit_subject_index_is_append_only();

CREATE TRIGGER audit_record_unindexed_no_truncate_tg
    BEFORE TRUNCATE ON audit_record_unindexed
    FOR EACH STATEMENT EXECUTE FUNCTION audit_subject_index_is_append_only();

-- A generation is filled, activated and retired, each once and in this direction; nothing else about it changes.
CREATE FUNCTION audit_subject_generation_moves_forward() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'audit_subject_generation rows are kept; % is not allowed', TG_OP;
    END IF;
    IF (NEW.generation, NEW.reason, NEW.rules_version, NEW.key_check, NEW.rebuild_request, NEW.backfill_up_to,
            NEW.started_at)
        IS DISTINCT FROM (OLD.generation, OLD.reason, OLD.rules_version, OLD.key_check, OLD.rebuild_request,
            OLD.backfill_up_to, OLD.started_at)
        OR NEW.filled_up_to < OLD.filled_up_to
        OR (OLD.activated_at IS NOT NULL AND NEW.activated_at IS DISTINCT FROM OLD.activated_at)
        OR OLD.retired_at IS NOT NULL THEN
        RAISE EXCEPTION 'audit_subject_generation % only moves forward', OLD.generation;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_subject_generation_forward_tg
    BEFORE UPDATE OR DELETE ON audit_subject_generation
    FOR EACH ROW EXECUTE FUNCTION audit_subject_generation_moves_forward();

CREATE TRIGGER audit_subject_generation_no_truncate_tg
    BEFORE TRUNCATE ON audit_subject_generation
    FOR EACH STATEMENT EXECUTE FUNCTION audit_subject_generation_moves_forward();
