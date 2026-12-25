-- The audit period a run judged (ADR-0033). Every version the service has run with stays as it was registered: moving a
-- period's start moves findings out of the verdict, so it needs a new version and leaves the old one on record.
CREATE TABLE audit_period_version (
    version       INTEGER     PRIMARY KEY CHECK (version > 0),
    starts_on     DATE        NOT NULL,
    time_zone     VARCHAR(64) NOT NULL,
    rationale     TEXT        NOT NULL CHECK (rationale <> ''),
    registered_at TIMESTAMPTZ NOT NULL
);

CREATE TRIGGER audit_period_version_append_only_tg
    BEFORE UPDATE OR DELETE ON audit_period_version
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER audit_period_version_no_truncate_tg
    BEFORE TRUNCATE ON audit_period_version
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

-- NULL for a run from before there were periods: it judged everything it found.
ALTER TABLE itgc_control_run ADD COLUMN period_version INTEGER REFERENCES audit_period_version (version);
-- population_size and population_sha256 are the period's; what came before it is counted here.
ALTER TABLE itgc_control_run ADD COLUMN population_before_period INTEGER NOT NULL DEFAULT 0
    CHECK (population_before_period >= 0);

-- A finding about something that happened before the period: on record like the others, and no part of the outcome.
ALTER TABLE itgc_finding ADD COLUMN before_period BOOLEAN NOT NULL DEFAULT FALSE;
