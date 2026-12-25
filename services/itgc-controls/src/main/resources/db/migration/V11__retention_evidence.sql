-- What ITGC-DAT-01 tests besides the cases' steps (V10): decisions about alerts outside a case, and what the monitoring
-- says it deleted. Ids, codes and times only. An event is stored once, by its id.
CREATE TABLE tested_alert_triage (
    event_id     UUID        PRIMARY KEY,
    alert_id     UUID        NOT NULL,
    verdict      VARCHAR(32) NOT NULL CHECK (verdict IN ('DISMISSED', 'DISMISSAL_UPHELD', 'DISMISSAL_OVERTURNED')),
    sampled      BOOLEAN     NOT NULL,
    dismissed_at TIMESTAMPTZ NOT NULL,
    reviewed_at  TIMESTAMPTZ
);

CREATE TABLE tested_deletion (
    event_id           UUID        PRIMARY KEY,
    item               VARCHAR(32) NOT NULL
        CHECK (item IN ('CASE_RECORD', 'DISMISSAL_RECORD', 'NOTES_KEY', 'PARTIES_KEY')),
    -- The case, or the dismissed alert.
    subject_id         UUID        NOT NULL,
    -- As the deletion says. Its period is calculated from the decision's own event instead.
    claimed_decided_at TIMESTAMPTZ NOT NULL,
    deleted_at         TIMESTAMPTZ NOT NULL
);

CREATE TRIGGER tested_alert_triage_append_only_tg BEFORE UPDATE OR DELETE ON tested_alert_triage
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER tested_alert_triage_no_truncate_tg BEFORE TRUNCATE ON tested_alert_triage
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER tested_deletion_append_only_tg BEFORE UPDATE OR DELETE ON tested_deletion
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();
CREATE TRIGGER tested_deletion_no_truncate_tg BEFORE TRUNCATE ON tested_deletion
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
