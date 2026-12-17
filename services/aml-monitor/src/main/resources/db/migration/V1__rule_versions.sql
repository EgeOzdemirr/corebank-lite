-- Transaction monitoring (ADR-0028): every rule version the service has run with. Alerts name one; a version keeps its
-- parameters for good, so a row is never changed or removed, not even by the service itself.
CREATE TABLE rule_version (
    rule_id          TEXT          NOT NULL CHECK (rule_id ~ '^R[0-9]{2}$'),
    version          INTEGER       NOT NULL CHECK (version > 0),
    weight           NUMERIC(8, 2) NOT NULL CHECK (weight > 0),
    -- The canonical text the digest covers: rule, version, weight and parameters, one "name=value" per line.
    parameters       TEXT          NOT NULL,
    parameter_digest CHAR(64)      NOT NULL CHECK (parameter_digest ~ '^[0-9a-f]{64}$'),
    registered_at    TIMESTAMPTZ   NOT NULL,
    PRIMARY KEY (rule_id, version)
);

CREATE FUNCTION rule_version_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'rule_version is append-only; % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER rule_version_append_only_tg
    BEFORE UPDATE OR DELETE ON rule_version
    FOR EACH ROW EXECUTE FUNCTION rule_version_is_append_only();

-- Row-level triggers do not fire for TRUNCATE; a statement-level trigger closes that gap.
CREATE TRIGGER rule_version_no_truncate_tg
    BEFORE TRUNCATE ON rule_version
    FOR EACH STATEMENT EXECUTE FUNCTION rule_version_is_append_only();
