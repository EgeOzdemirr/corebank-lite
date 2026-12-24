-- What a control's report shows in full besides its findings and sample (ADR-0033), such as every privileged account
-- with its owner and reason, and who gave whom a role. Evidence like the rest of a run: never changed, never removed.
CREATE TABLE itgc_evidence (
    run_id       UUID         NOT NULL REFERENCES itgc_control_run (id),
    line_number  INTEGER      NOT NULL CHECK (line_number > 0),
    -- The report table the line belongs to.
    kind         VARCHAR(32)  NOT NULL,
    subject_id   VARCHAR(255) NOT NULL,
    subject_name VARCHAR(255) NOT NULL,
    facts        JSONB        NOT NULL,
    PRIMARY KEY (run_id, line_number)
);

CREATE TRIGGER itgc_evidence_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_evidence
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_evidence_no_truncate_tg
    BEFORE TRUNCATE ON itgc_evidence
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
