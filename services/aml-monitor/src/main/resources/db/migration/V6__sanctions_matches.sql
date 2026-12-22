-- The listed entry an R05 alert matched (ADR-0031): the list version and the entry's id, which sanctions_list_entry
-- keeps for good, and how alike the names were. Identifiers and the similarity only: neither name is stored here. Every
-- matching name is an alert of its own; the grouping key (account/list/entry) is the same for all alerts on one account
-- and entry, whatever the list version, so a case can collect them.
-- Append-only, as the alert it belongs to.
CREATE TABLE aml_alert_sanctions_match (
    alert_id        UUID         PRIMARY KEY REFERENCES aml_alert (alert_id),
    list_version_id UUID         NOT NULL,
    list_entry_id   TEXT         NOT NULL,
    similarity      NUMERIC(5, 4) NOT NULL CHECK (similarity > 0 AND similarity <= 1),
    grouping_key    TEXT         NOT NULL CHECK (grouping_key ~ '^[0-9a-f-]{36}/[A-Z_]+/.+$'),
    CONSTRAINT aml_alert_sanctions_match_entry_fk FOREIGN KEY (list_version_id, list_entry_id)
        REFERENCES sanctions_list_entry (version_id, entry_id)
);

CREATE INDEX aml_alert_sanctions_match_grouping_ix ON aml_alert_sanctions_match (grouping_key);

CREATE TRIGGER aml_alert_sanctions_match_append_only_tg BEFORE UPDATE OR DELETE ON aml_alert_sanctions_match
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_alert_sanctions_match_no_truncate_tg BEFORE TRUNCATE ON aml_alert_sanctions_match
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
