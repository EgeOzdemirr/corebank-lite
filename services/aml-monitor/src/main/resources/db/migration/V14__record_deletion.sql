-- The end of the record of a decided alert (K6, ADR-0034): 8 years after its case was closed or its dismissal was final,
-- everything about it is deleted. Until then the tables stay append-only; the only way out is this one.

-- What was deleted, kept for good: ids and times only. A row is written before the rows it names are deleted, and only
-- if the record is due, so that nothing can be deleted early or without leaving this trace.
CREATE TABLE aml_record_deletion (
    kind       TEXT        NOT NULL CHECK (kind IN ('CASE', 'ALERT')),
    record_id  UUID        NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (kind, record_id)
);

-- The period is here a second time on purpose, as in V13: a wrong setting must not delete records for good.
CREATE FUNCTION aml_record_deletion_is_due() RETURNS trigger AS $$
BEGIN
    IF NEW.decided_at > now() - interval '70128 hours' THEN
        RAISE EXCEPTION 'the record of % % is kept for 8 years', NEW.kind, NEW.record_id;
    END IF;
    IF NEW.kind = 'CASE'
        AND (EXISTS (SELECT 1 FROM aml_evidence_key WHERE case_id = NEW.record_id)
             OR NOT EXISTS (SELECT 1 FROM aml_case
                             WHERE case_id = NEW.record_id AND status = 'CLOSED' AND closed_at = NEW.decided_at)) THEN
        RAISE EXCEPTION 'case % is not closed, or its evidence key is not destroyed yet', NEW.record_id;
    END IF;
    IF NEW.kind = 'ALERT'
        AND NOT EXISTS (SELECT 1 FROM aml_alert_decision
                         WHERE alert_id = NEW.record_id AND outcome IS NOT NULL AND decided_at = NEW.decided_at) THEN
        RAISE EXCEPTION 'alert % is not decided', NEW.record_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_record_deletion_due_tg BEFORE INSERT ON aml_record_deletion
    FOR EACH ROW EXECUTE FUNCTION aml_record_deletion_is_due();
CREATE TRIGGER aml_record_deletion_append_only_tg BEFORE UPDATE OR DELETE ON aml_record_deletion
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_record_deletion_no_truncate_tg BEFORE TRUNCATE ON aml_record_deletion
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

CREATE FUNCTION aml_alert_row_may_go() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM aml_record_deletion WHERE kind = 'ALERT' AND record_id = OLD.alert_id) THEN
        RAISE EXCEPTION '% is append-only; alert % is not due for deletion', TG_TABLE_NAME, OLD.alert_id;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION aml_case_row_may_go() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM aml_record_deletion WHERE kind = 'CASE' AND record_id = OLD.case_id) THEN
        RAISE EXCEPTION '% is append-only; case % is not due for deletion', TG_TABLE_NAME, OLD.case_id;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

-- Parties are erased in place while an alert names their transfer; the empty row goes with the last of those alerts.
CREATE FUNCTION aml_alert_party_row_may_go() RETURNS trigger AS $$
BEGIN
    IF OLD.state = 'KEPT' OR EXISTS (SELECT 1 FROM aml_alert_transfer WHERE transfer_id = OLD.transfer_id) THEN
        RAISE EXCEPTION 'the parties of transfer % are not erased, or an alert names it', OLD.transfer_id;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

-- Every table keeps its rule for changes and gets one for deletions.
DROP TRIGGER aml_alert_append_only_tg ON aml_alert;
CREATE TRIGGER aml_alert_append_only_tg BEFORE UPDATE ON aml_alert
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_deletion_tg BEFORE DELETE ON aml_alert
    FOR EACH ROW EXECUTE FUNCTION aml_alert_row_may_go();

DROP TRIGGER aml_alert_trigger_append_only_tg ON aml_alert_trigger;
CREATE TRIGGER aml_alert_trigger_append_only_tg BEFORE UPDATE ON aml_alert_trigger
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_trigger_deletion_tg BEFORE DELETE ON aml_alert_trigger
    FOR EACH ROW EXECUTE FUNCTION aml_alert_row_may_go();

DROP TRIGGER aml_alert_transfer_append_only_tg ON aml_alert_transfer;
CREATE TRIGGER aml_alert_transfer_append_only_tg BEFORE UPDATE ON aml_alert_transfer
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_transfer_deletion_tg BEFORE DELETE ON aml_alert_transfer
    FOR EACH ROW EXECUTE FUNCTION aml_alert_row_may_go();

DROP TRIGGER aml_alert_sanctions_match_append_only_tg ON aml_alert_sanctions_match;
CREATE TRIGGER aml_alert_sanctions_match_append_only_tg BEFORE UPDATE ON aml_alert_sanctions_match
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_sanctions_match_deletion_tg BEFORE DELETE ON aml_alert_sanctions_match
    FOR EACH ROW EXECUTE FUNCTION aml_alert_row_may_go();

DROP TRIGGER aml_alert_dismissal_change_tg ON aml_alert_dismissal;
CREATE TRIGGER aml_alert_dismissal_change_tg BEFORE INSERT OR UPDATE ON aml_alert_dismissal
    FOR EACH ROW EXECUTE FUNCTION aml_alert_dismissal_is_allowed();
CREATE TRIGGER aml_alert_dismissal_deletion_tg BEFORE DELETE ON aml_alert_dismissal
    FOR EACH ROW EXECUTE FUNCTION aml_alert_row_may_go();

DROP TRIGGER aml_case_alert_append_only_tg ON aml_case_alert;
CREATE TRIGGER aml_case_alert_append_only_tg BEFORE UPDATE ON aml_case_alert
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_case_alert_deletion_tg BEFORE DELETE ON aml_case_alert
    FOR EACH ROW EXECUTE FUNCTION aml_alert_row_may_go();

DROP TRIGGER aml_case_change_tg ON aml_case;
CREATE TRIGGER aml_case_change_tg BEFORE UPDATE ON aml_case
    FOR EACH ROW EXECUTE FUNCTION aml_case_change_is_allowed();
CREATE TRIGGER aml_case_deletion_tg BEFORE DELETE ON aml_case
    FOR EACH ROW EXECUTE FUNCTION aml_case_row_may_go();

DROP TRIGGER aml_case_step_append_only_tg ON aml_case_step;
CREATE TRIGGER aml_case_step_append_only_tg BEFORE UPDATE ON aml_case_step
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_case_step_deletion_tg BEFORE DELETE ON aml_case_step
    FOR EACH ROW EXECUTE FUNCTION aml_case_row_may_go();

DROP TRIGGER aml_evidence_pack_append_only_tg ON aml_evidence_pack;
CREATE TRIGGER aml_evidence_pack_append_only_tg BEFORE UPDATE ON aml_evidence_pack
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_evidence_pack_deletion_tg BEFORE DELETE ON aml_evidence_pack
    FOR EACH ROW EXECUTE FUNCTION aml_case_row_may_go();

DROP TRIGGER aml_alert_party_change_tg ON aml_alert_party;
CREATE TRIGGER aml_alert_party_change_tg BEFORE UPDATE ON aml_alert_party
    FOR EACH ROW EXECUTE FUNCTION aml_alert_party_change_is_allowed();
CREATE TRIGGER aml_alert_party_deletion_tg BEFORE DELETE ON aml_alert_party
    FOR EACH ROW EXECUTE FUNCTION aml_alert_party_row_may_go();

-- A whitelist entry ends up to a year after the alert it was proposed from and its note is kept for 8 years after that
-- (ADR-0031), so it outlives the alert. It keeps the alert's id, which the audit trail still knows.
ALTER TABLE sanctions_whitelist DROP CONSTRAINT sanctions_whitelist_alert_id_fkey;

CREATE INDEX aml_case_closed_ix ON aml_case (closed_at) WHERE status = 'CLOSED';
CREATE INDEX customer_risk_contribution_alert_ix ON customer_risk_contribution (alert_id);
