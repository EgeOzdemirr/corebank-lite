-- Evidence packs of the audit period (ADR-0034): the ZIP as it was made, for good, with the SHA-256 of its manifest,
-- which the audit trail keeps too. Everything in it that says whom it is about is encrypted with the pack's own key.
CREATE TABLE itgc_evidence_pack (
    id              UUID         PRIMARY KEY,
    -- Always the whole period, from its start up to the moment the pack was made; nobody chooses a part of it.
    period_version  INTEGER      NOT NULL REFERENCES audit_period_version (version),
    covers_from     TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL CHECK (created_by <> ''),
    created_at      TIMESTAMPTZ  NOT NULL,
    manifest_sha256 CHAR(64)     NOT NULL CHECK (manifest_sha256 ~ '^[0-9a-f]{64}$'),
    content         BYTEA        NOT NULL CHECK (length(content) > 0)
);

CREATE INDEX itgc_evidence_pack_latest_ix ON itgc_evidence_pack (created_at DESC);

CREATE TRIGGER itgc_evidence_pack_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_evidence_pack
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_evidence_pack_no_truncate_tg
    BEFORE TRUNCATE ON itgc_evidence_pack
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

-- The packs' keys, encrypted with ITGC_PII_KEYS and bound to their pack. Deleting a row destroys the key; the pack and
-- its digest never change.
CREATE TABLE itgc_evidence_key (
    pack_id       UUID  PRIMARY KEY REFERENCES itgc_evidence_pack (id),
    encrypted_key BYTEA NOT NULL
);

-- A key is destroyed 8 years after its pack was made, and not earlier. The period is here a second time on purpose: a
-- wrong setting would destroy evidence for good, so shortening it takes a migration too. In hours, because the length
-- of a day depends on the session's time zone.
CREATE FUNCTION itgc_evidence_key_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'DELETE' THEN
        RAISE EXCEPTION 'an evidence key is never changed; % is not allowed', TG_OP;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM itgc_evidence_pack
                    WHERE id = OLD.pack_id AND created_at <= now() - interval '70128 hours') THEN
        RAISE EXCEPTION 'the key of evidence pack % is not due for destruction', OLD.pack_id;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER itgc_evidence_key_change_tg
    BEFORE UPDATE OR DELETE ON itgc_evidence_key
    FOR EACH ROW EXECUTE FUNCTION itgc_evidence_key_change_is_allowed();

CREATE TRIGGER itgc_evidence_key_no_truncate_tg
    BEFORE TRUNCATE ON itgc_evidence_key
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
