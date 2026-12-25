-- Which of a run's findings were covered by a risk acceptance when it ran (ADR-0033). The finding itself stays as it is;
-- the run's evidence holds the acceptance in full. Whether an acceptance still counts today is never stored.
CREATE TABLE itgc_accepted_finding (
    run_id        UUID        NOT NULL,
    line_number   INTEGER     NOT NULL,
    acceptance_id VARCHAR(32) NOT NULL,
    PRIMARY KEY (run_id, line_number),
    FOREIGN KEY (run_id, line_number) REFERENCES itgc_finding (run_id, line_number)
);

CREATE TRIGGER itgc_accepted_finding_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_accepted_finding
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_accepted_finding_no_truncate_tg
    BEFORE TRUNCATE ON itgc_accepted_finding
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
