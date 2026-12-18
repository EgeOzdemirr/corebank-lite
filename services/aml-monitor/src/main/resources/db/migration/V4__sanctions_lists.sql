-- Sanctions lists (ADR-0031): every publication loaded, with its entries and their names as the list wrote them. A
-- sanctions alert names the version it matched (PR 12), so a version is kept for good and never changed: every table
-- refuses updates, deletes and truncation, as rule_version does. The lists in the repository are synthetic.
CREATE TABLE sanctions_list_version (
    version_id   UUID        PRIMARY KEY,
    source       TEXT        NOT NULL CHECK (source IN ('OFAC_SDN', 'UN_CONSOLIDATED', 'EU_FSF')),
    published_at TIMESTAMPTZ NOT NULL,
    file_sha256  CHAR(64)    NOT NULL CHECK (file_sha256 ~ '^[0-9a-f]{64}$'),
    entry_count  INTEGER     NOT NULL CHECK (entry_count > 0),
    -- The actor that loaded it: system:sanctions-list-load for a list loaded at start-up.
    loaded_by    TEXT        NOT NULL CHECK (loaded_by <> ''),
    loaded_at    TIMESTAMPTZ NOT NULL,
    UNIQUE (source, file_sha256)
);

CREATE TABLE sanctions_list_entry (
    version_id UUID NOT NULL REFERENCES sanctions_list_version (version_id),
    -- The list's own id of the entry: OFAC's uid, the UN's reference number, the EU's logical id.
    entry_id   TEXT NOT NULL CHECK (entry_id ~ '^[A-Za-z0-9][A-Za-z0-9._/-]{0,63}$'),
    party_type TEXT NOT NULL CHECK (party_type IN ('INDIVIDUAL', 'ENTITY')),
    PRIMARY KEY (version_id, entry_id)
);

-- An entry's names in the list's order: position 0 is its primary name, the others its aliases.
CREATE TABLE sanctions_list_name (
    version_id UUID    NOT NULL,
    entry_id   TEXT    NOT NULL,
    position   INTEGER NOT NULL CHECK (position >= 0),
    name       TEXT    NOT NULL CHECK (name <> '' AND length(name) <= 400),
    PRIMARY KEY (version_id, entry_id, position),
    FOREIGN KEY (version_id, entry_id) REFERENCES sanctions_list_entry (version_id, entry_id)
);

CREATE FUNCTION sanctions_list_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER sanctions_list_version_append_only_tg
    BEFORE UPDATE OR DELETE ON sanctions_list_version
    FOR EACH ROW EXECUTE FUNCTION sanctions_list_is_append_only();
CREATE TRIGGER sanctions_list_version_no_truncate_tg
    BEFORE TRUNCATE ON sanctions_list_version
    FOR EACH STATEMENT EXECUTE FUNCTION sanctions_list_is_append_only();
CREATE TRIGGER sanctions_list_entry_append_only_tg
    BEFORE UPDATE OR DELETE ON sanctions_list_entry
    FOR EACH ROW EXECUTE FUNCTION sanctions_list_is_append_only();
CREATE TRIGGER sanctions_list_entry_no_truncate_tg
    BEFORE TRUNCATE ON sanctions_list_entry
    FOR EACH STATEMENT EXECUTE FUNCTION sanctions_list_is_append_only();
CREATE TRIGGER sanctions_list_name_append_only_tg
    BEFORE UPDATE OR DELETE ON sanctions_list_name
    FOR EACH ROW EXECUTE FUNCTION sanctions_list_is_append_only();
CREATE TRIGGER sanctions_list_name_no_truncate_tg
    BEFORE TRUNCATE ON sanctions_list_name
    FOR EACH STATEMENT EXECUTE FUNCTION sanctions_list_is_append_only();
