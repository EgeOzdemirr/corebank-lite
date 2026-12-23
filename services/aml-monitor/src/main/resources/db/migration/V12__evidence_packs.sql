-- The evidence of a closed case as one ZIP file (ADR-0034), stored in the transaction that closes the case and never
-- changed. The digest of its manifest goes to the audit trail in the same transaction. No name, IBAN or note is in it.
CREATE TABLE aml_evidence_pack (
    case_id         UUID    PRIMARY KEY REFERENCES aml_case (case_id),
    case_version    INTEGER NOT NULL CHECK (case_version > 0),
    manifest_sha256 TEXT    NOT NULL CHECK (manifest_sha256 ~ '^[0-9a-f]{64}$'),
    content         BYTEA   NOT NULL CHECK (length(content) > 0)
);

CREATE FUNCTION aml_evidence_pack_is_allowed() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM aml_case
                    WHERE case_id = NEW.case_id AND status = 'CLOSED' AND version = NEW.case_version) THEN
        RAISE EXCEPTION 'an evidence pack is of a closed case, as it was closed';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_evidence_pack_closed_tg BEFORE INSERT ON aml_evidence_pack
    FOR EACH ROW EXECUTE FUNCTION aml_evidence_pack_is_allowed();
CREATE TRIGGER aml_evidence_pack_append_only_tg BEFORE UPDATE OR DELETE ON aml_evidence_pack
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_evidence_pack_no_truncate_tg BEFORE TRUNCATE ON aml_evidence_pack
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
