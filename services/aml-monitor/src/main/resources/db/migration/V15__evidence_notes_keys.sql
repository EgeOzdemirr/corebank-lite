-- The notes of an evidence pack get a key of their own (ADR-0034, the owner's decision of 2026-12-24). A note is the
-- reason of a decision: it is kept as long as the case record and auditors may read it. The parties are neither. So
-- aml_evidence_key (V13) holds the parties' keys, with their periods, and this table the notes' keys. A pack made before
-- has both parts in one file; its key opens names and IBANs, so it stays among the parties' keys.
CREATE TABLE aml_evidence_notes_key (
    case_id       UUID  PRIMARY KEY REFERENCES aml_evidence_pack (case_id),
    encrypted_key BYTEA NOT NULL
);

-- As in V13, the period is here a second time on purpose: 8 years after the closure, whatever the outcome.
CREATE FUNCTION aml_evidence_notes_key_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'DELETE' THEN
        RAISE EXCEPTION 'an evidence key is never changed; % is not allowed', TG_OP;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM aml_case
                    WHERE case_id = OLD.case_id AND status = 'CLOSED'
                      AND closed_at <= now() - interval '70128 hours') THEN
        RAISE EXCEPTION 'the key of the notes of case % is not due for destruction', OLD.case_id;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_evidence_notes_key_change_tg BEFORE UPDATE OR DELETE ON aml_evidence_notes_key
    FOR EACH ROW EXECUTE FUNCTION aml_evidence_notes_key_change_is_allowed();
CREATE TRIGGER aml_evidence_notes_key_no_truncate_tg BEFORE TRUNCATE ON aml_evidence_notes_key
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

-- V14's rule, with both keys: a case is deleted once neither is kept, so that no key goes without its event.
CREATE OR REPLACE FUNCTION aml_record_deletion_is_due() RETURNS trigger AS $$
BEGIN
    IF NEW.decided_at > now() - interval '70128 hours' THEN
        RAISE EXCEPTION 'the record of % % is kept for 8 years', NEW.kind, NEW.record_id;
    END IF;
    IF NEW.kind = 'CASE'
        AND (EXISTS (SELECT 1 FROM aml_evidence_key WHERE case_id = NEW.record_id)
             OR EXISTS (SELECT 1 FROM aml_evidence_notes_key WHERE case_id = NEW.record_id)
             OR NOT EXISTS (SELECT 1 FROM aml_case
                             WHERE case_id = NEW.record_id AND status = 'CLOSED' AND closed_at = NEW.decided_at)) THEN
        RAISE EXCEPTION 'case % is not closed, or an evidence key of it is not destroyed yet', NEW.record_id;
    END IF;
    IF NEW.kind = 'ALERT'
        AND NOT EXISTS (SELECT 1 FROM aml_alert_decision
                         WHERE alert_id = NEW.record_id AND outcome IS NOT NULL AND decided_at = NEW.decided_at) THEN
        RAISE EXCEPTION 'alert % is not decided', NEW.record_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
