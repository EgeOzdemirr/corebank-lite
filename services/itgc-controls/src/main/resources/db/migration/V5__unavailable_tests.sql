-- One test of a control without an answer (ADR-0033): the account that nobody uses, for one, cannot be found while the
-- realm's logins go back fewer days than the test looks. The others' findings stand; the run is never EFFECTIVE.
CREATE TABLE itgc_unavailable_test (
    run_id UUID        NOT NULL REFERENCES itgc_control_run (id),
    -- The code of the findings the test makes.
    test   VARCHAR(64) NOT NULL,
    reason VARCHAR(32) NOT NULL,
    PRIMARY KEY (run_id, test)
);

CREATE TRIGGER itgc_unavailable_test_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_unavailable_test
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_unavailable_test_no_truncate_tg
    BEFORE TRUNCATE ON itgc_unavailable_test
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

-- A run without a verdict may now have read its source: all of what it tested, or nothing at all.
ALTER TABLE itgc_control_run DROP CONSTRAINT itgc_control_run_source_ck;
ALTER TABLE itgc_control_run ADD CONSTRAINT itgc_control_run_source_ck CHECK (
    ((outcome = 'SOURCE_UNAVAILABLE') = (unavailable_reason IS NOT NULL))
    AND ((population_sha256 IS NULL) = (sample_seed IS NULL))
    AND (population_sha256 IS NOT NULL OR (outcome = 'SOURCE_UNAVAILABLE' AND population_size = 0)));
