-- Every version of the approval thresholds and limits, with its values (ADR-0033): events name the version that decided
-- whether a transfer needs a checker, so what a version meant must stay on record.
CREATE TABLE transfer_policy_version (
    version       INTEGER     PRIMARY KEY CHECK (version > 0),
    -- One line per currency.
    content       TEXT        NOT NULL CHECK (content <> ''),
    registered_at TIMESTAMPTZ NOT NULL
);

CREATE FUNCTION transfer_policy_version_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER transfer_policy_version_append_only_tg BEFORE UPDATE OR DELETE ON transfer_policy_version
    FOR EACH ROW EXECUTE FUNCTION transfer_policy_version_is_append_only();
CREATE TRIGGER transfer_policy_version_no_truncate_tg BEFORE TRUNCATE ON transfer_policy_version
    FOR EACH STATEMENT EXECUTE FUNCTION transfer_policy_version_is_append_only();

-- Null for a transfer requested before the policy had versions. The policy is registered before any transfer is.
ALTER TABLE transfer ADD COLUMN approval_policy_version INTEGER REFERENCES transfer_policy_version (version);
