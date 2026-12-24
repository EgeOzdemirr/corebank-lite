-- IT general controls (ADR-0033): every version of the segregation of duties matrix the service has run with. A finding
-- names the version it was made with, so a row is never changed or removed, not even by the service itself.
CREATE TABLE sod_matrix_version (
    version       INTEGER     PRIMARY KEY CHECK (version > 0),
    -- One line per conflicting pair, with its reason, and per service role.
    content       TEXT        NOT NULL CHECK (content <> ''),
    registered_at TIMESTAMPTZ NOT NULL
);

CREATE FUNCTION itgc_record_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER sod_matrix_version_append_only_tg
    BEFORE UPDATE OR DELETE ON sod_matrix_version
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

-- Row-level triggers do not fire for TRUNCATE; a statement-level trigger closes that gap.
CREATE TRIGGER sod_matrix_version_no_truncate_tg
    BEFORE TRUNCATE ON sod_matrix_version
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
