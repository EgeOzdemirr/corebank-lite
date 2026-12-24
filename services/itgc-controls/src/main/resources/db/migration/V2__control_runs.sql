-- Every run of every IT general control (ADR-0033): what it judged by, its outcome, what it found and the sample an
-- auditor tests again by hand. All of it is evidence, so no row is ever changed or removed, not even by the service itself.
CREATE TABLE itgc_control_run (
    id                 UUID         PRIMARY KEY,
    control_id         VARCHAR(16)  NOT NULL,
    control_version    INTEGER      NOT NULL CHECK (control_version > 0),
    -- The versioned data the control judged by, such as 'sod-matrix v2'.
    basis              VARCHAR(100) NOT NULL CHECK (basis <> ''),
    outcome            VARCHAR(20)  NOT NULL CHECK (outcome IN ('EFFECTIVE', 'NOT_EFFECTIVE', 'SOURCE_UNAVAILABLE')),
    unavailable_reason VARCHAR(32),
    population_size    INTEGER      NOT NULL CHECK (population_size >= 0),
    -- SHA-256 of the subject ids in ascending order, one per line: proves the population without keeping it.
    population_sha256  CHAR(64),
    -- The sample is the items whose SHA-256 of "seed:subject id" is lowest.
    sample_seed        VARCHAR(64),
    started_at         TIMESTAMPTZ  NOT NULL,
    finished_at        TIMESTAMPTZ  NOT NULL CHECK (finished_at >= started_at),
    -- Without its source a run has a reason and nothing else; with it, everything but a reason.
    CONSTRAINT itgc_control_run_source_ck CHECK (
        (outcome = 'SOURCE_UNAVAILABLE' AND unavailable_reason IS NOT NULL AND population_size = 0
            AND population_sha256 IS NULL AND sample_seed IS NULL)
        OR (outcome <> 'SOURCE_UNAVAILABLE' AND unavailable_reason IS NULL
            AND population_sha256 IS NOT NULL AND sample_seed IS NOT NULL))
);

CREATE INDEX itgc_control_run_latest_ix ON itgc_control_run (control_id, finished_at DESC);

CREATE TABLE itgc_finding (
    run_id       UUID         NOT NULL REFERENCES itgc_control_run (id),
    line_number  INTEGER      NOT NULL CHECK (line_number > 0),
    code         VARCHAR(64)  NOT NULL,
    subject_id   VARCHAR(255) NOT NULL,
    subject_name VARCHAR(255) NOT NULL,
    -- What the breach is, such as the two roles; with code and subject it follows a finding from run to run.
    matter       VARCHAR(255) NOT NULL,
    PRIMARY KEY (run_id, line_number),
    UNIQUE (run_id, code, subject_id, matter)
);

CREATE TABLE itgc_sample (
    run_id       UUID         NOT NULL REFERENCES itgc_control_run (id),
    line_number  INTEGER      NOT NULL CHECK (line_number > 0),
    subject_id   VARCHAR(255) NOT NULL,
    subject_name VARCHAR(255) NOT NULL,
    -- What the test looked at, as it was then.
    facts        JSONB        NOT NULL,
    PRIMARY KEY (run_id, line_number),
    UNIQUE (run_id, subject_id)
);

CREATE TRIGGER itgc_control_run_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_control_run
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_control_run_no_truncate_tg
    BEFORE TRUNCATE ON itgc_control_run
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_finding_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_finding
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_finding_no_truncate_tg
    BEFORE TRUNCATE ON itgc_finding
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_sample_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_sample
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_sample_no_truncate_tg
    BEFORE TRUNCATE ON itgc_sample
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
