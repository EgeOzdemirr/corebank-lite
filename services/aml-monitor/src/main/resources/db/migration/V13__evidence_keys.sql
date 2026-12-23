-- The keys of the evidence packs' encrypted parts (ADR-0034). The notes and parties of a case are in its pack under a
-- key of the case's own, stored here encrypted with AML_PII_KEYS and bound to the case. When the personal data of the
-- case may no longer be kept, this row is deleted and nothing else: the pack and its digest never change.
CREATE TABLE aml_evidence_key (
    case_id       UUID  PRIMARY KEY REFERENCES aml_evidence_pack (case_id),
    encrypted_key BYTEA NOT NULL
);

-- A key is destroyed only when its time has come: 90 days after a false positive, 8 years after any other outcome
-- (K6). The periods are here a second time on purpose. A wrong setting or a mistake in the job would destroy evidence
-- for good, so shortening a period takes a migration too. In hours, because the length of a day depends on the
-- session's time zone.
CREATE FUNCTION aml_evidence_key_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'DELETE' THEN
        RAISE EXCEPTION 'an evidence key is never changed; % is not allowed', TG_OP;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM aml_case
                    WHERE case_id = OLD.case_id AND status = 'CLOSED'
                      AND closed_at <= now() - CASE proposed_outcome
                                                   WHEN 'FALSE_POSITIVE' THEN interval '2160 hours'
                                                   ELSE interval '70128 hours'
                                               END) THEN
        RAISE EXCEPTION 'the evidence key of case % is not due for destruction', OLD.case_id;
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_evidence_key_change_tg BEFORE UPDATE OR DELETE ON aml_evidence_key
    FOR EACH ROW EXECUTE FUNCTION aml_evidence_key_change_is_allowed();
CREATE TRIGGER aml_evidence_key_no_truncate_tg BEFORE TRUNCATE ON aml_evidence_key
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
