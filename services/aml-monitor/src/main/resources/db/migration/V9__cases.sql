-- What the AML staff decide about alerts (ADR-0032). Alerts stay as they were stored; whether one is new, dismissed or
-- in a case follows from the tables here. Notes may describe a person: they are stored only encrypted with
-- AML_PII_KEYS (ADR-0030), bound to table, column and row id.

-- One analyst dismissed an alert (K10). A share is sampled, and a supervisor who is somebody else reviews those. An
-- overturned dismissal stays on record; its alert goes into a case.
CREATE TABLE aml_alert_dismissal (
    alert_id     UUID        PRIMARY KEY REFERENCES aml_alert (alert_id),
    reason_code  TEXT        NOT NULL CHECK (reason_code IN ('EXPECTED_ACTIVITY', 'KNOWN_COUNTERPARTY',
                                 'ALREADY_REVIEWED', 'DATA_ERROR')),
    note         BYTEA       NOT NULL,
    dismissed_by TEXT        NOT NULL,
    dismissed_at TIMESTAMPTZ NOT NULL,
    sampled      BOOLEAN     NOT NULL,
    verdict      TEXT        CHECK (verdict IN ('UPHELD', 'OVERTURNED')),
    reviewed_by  TEXT,
    reviewed_at  TIMESTAMPTZ,
    CONSTRAINT aml_alert_dismissal_review_ck CHECK (
        (verdict IS NULL) = (reviewed_by IS NULL) AND (verdict IS NULL) = (reviewed_at IS NULL)
        AND (verdict IS NULL OR sampled)),
    CONSTRAINT aml_alert_dismissal_four_eyes_ck CHECK (reviewed_by <> dismissed_by)
);

CREATE INDEX aml_alert_dismissal_awaiting_review_ix ON aml_alert_dismissal (dismissed_at, alert_id)
    WHERE sampled AND verdict IS NULL;

-- A case as it is after its latest step; the version is that step's number.
CREATE TABLE aml_case (
    case_id          UUID        PRIMARY KEY,
    account_id       UUID        NOT NULL,
    status           TEXT        NOT NULL CHECK (status IN ('OPEN', 'UNDER_REVIEW', 'PENDING_CLOSURE', 'CLOSED')),
    version          INTEGER     NOT NULL CHECK (version > 0),
    opened_by        TEXT        NOT NULL,
    opened_at        TIMESTAMPTZ NOT NULL,
    assigned_to      TEXT,
    proposed_outcome TEXT        CHECK (proposed_outcome IN ('FALSE_POSITIVE', 'TRUE_POSITIVE_NO_REPORT',
                                     'STR_DRAFTED')),
    proposed_reason  TEXT,
    proposed_by      TEXT,
    proposed_at      TIMESTAMPTZ,
    closed_by        TEXT,
    closed_at        TIMESTAMPTZ,
    CONSTRAINT aml_case_assigned_ck CHECK ((status = 'OPEN') = (assigned_to IS NULL)),
    CONSTRAINT aml_case_proposed_ck CHECK (
        (status IN ('PENDING_CLOSURE', 'CLOSED')) = (proposed_outcome IS NOT NULL)
        AND (proposed_outcome IS NULL) = (proposed_reason IS NULL)
        AND (proposed_outcome IS NULL) = (proposed_by IS NULL) AND (proposed_outcome IS NULL) = (proposed_at IS NULL)),
    CONSTRAINT aml_case_closed_ck CHECK (
        (status = 'CLOSED') = (closed_by IS NOT NULL) AND (closed_by IS NULL) = (closed_at IS NULL)),
    CONSTRAINT aml_case_four_eyes_ck CHECK (
        closed_by <> opened_by AND closed_by <> assigned_to AND closed_by <> proposed_by)
);

CREATE INDEX aml_case_status_ix ON aml_case (status, opened_at, case_id);

-- Everything that happened to a case, in order, for good.
CREATE TABLE aml_case_step (
    step_id     UUID        PRIMARY KEY,
    case_id     UUID        NOT NULL REFERENCES aml_case (case_id),
    number      INTEGER     NOT NULL CHECK (number > 0),
    action      TEXT        NOT NULL CHECK (action IN ('OPENED', 'ALERTS_ADDED', 'REPEATS_COLLECTED', 'ASSIGNED',
                                'NOTE_ADDED', 'CLOSURE_PROPOSED', 'CLOSURE_RETURNED', 'CLOSED')),
    actor       TEXT        NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    reason_code TEXT,
    note        BYTEA,
    CONSTRAINT aml_case_step_number_uk UNIQUE (case_id, number),
    CONSTRAINT aml_case_step_reason_ck CHECK (
        (action IN ('CLOSURE_PROPOSED', 'CLOSURE_RETURNED', 'CLOSED')) = (reason_code IS NOT NULL)),
    CONSTRAINT aml_case_step_note_ck CHECK (
        (action IN ('NOTE_ADDED', 'CLOSURE_PROPOSED', 'CLOSURE_RETURNED')) = (note IS NOT NULL))
);

-- An alert belongs to at most one case, and joined it in one of its steps.
CREATE TABLE aml_case_alert (
    alert_id UUID PRIMARY KEY REFERENCES aml_alert (alert_id),
    case_id  UUID NOT NULL REFERENCES aml_case (case_id),
    step_id  UUID NOT NULL REFERENCES aml_case_step (step_id)
);

CREATE INDEX aml_case_alert_case_ix ON aml_case_alert (case_id);
CREATE INDEX aml_case_alert_step_ix ON aml_case_alert (step_id);
CREATE INDEX aml_alert_queue_ix ON aml_alert (detected_at, alert_id);

-- One person never dismisses a sanctions alert, and an alert is dismissed or in a case, not both. The only change to a
-- dismissal is its review.
CREATE FUNCTION aml_alert_dismissal_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF EXISTS (SELECT 1 FROM aml_alert_sanctions_match WHERE alert_id = NEW.alert_id) THEN
            RAISE EXCEPTION 'a sanctions alert is closed only through a case';
        END IF;
        IF EXISTS (SELECT 1 FROM aml_case_alert WHERE alert_id = NEW.alert_id) THEN
            RAISE EXCEPTION 'an alert in a case is not dismissed';
        END IF;
        RETURN NEW;
    END IF;
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'aml_alert_dismissal rows are never removed; % is not allowed', TG_OP;
    END IF;
    IF OLD.verdict IS NOT NULL
        OR ROW(NEW.alert_id, NEW.reason_code, NEW.note, NEW.dismissed_by, NEW.dismissed_at, NEW.sampled)
           IS DISTINCT FROM ROW(OLD.alert_id, OLD.reason_code, OLD.note, OLD.dismissed_by, OLD.dismissed_at,
               OLD.sampled) THEN
        RAISE EXCEPTION 'a dismissal is kept as it was made, and reviewed once';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_alert_dismissal_change_tg BEFORE INSERT OR UPDATE OR DELETE ON aml_alert_dismissal
    FOR EACH ROW EXECUTE FUNCTION aml_alert_dismissal_is_allowed();
CREATE TRIGGER aml_alert_dismissal_no_truncate_tg BEFORE TRUNCATE ON aml_alert_dismissal
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

CREATE FUNCTION aml_case_alert_is_allowed() RETURNS trigger AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM aml_alert_dismissal
                WHERE alert_id = NEW.alert_id AND verdict IS DISTINCT FROM 'OVERTURNED') THEN
        RAISE EXCEPTION 'a dismissed alert joins no case';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_case_alert_dismissed_tg BEFORE INSERT ON aml_case_alert
    FOR EACH ROW EXECUTE FUNCTION aml_case_alert_is_allowed();

-- A case moves one step at a time, only along the paths the domain knows, and a closed one never again.
CREATE FUNCTION aml_case_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'aml_case rows are never removed; % is not allowed', TG_OP;
    END IF;
    IF ROW(NEW.case_id, NEW.account_id, NEW.opened_by, NEW.opened_at)
       IS DISTINCT FROM ROW(OLD.case_id, OLD.account_id, OLD.opened_by, OLD.opened_at)
        OR NEW.version <> OLD.version + 1 THEN
        RAISE EXCEPTION 'an aml_case keeps its origin and counts its steps';
    END IF;
    IF (OLD.status, NEW.status) NOT IN (('OPEN', 'OPEN'), ('OPEN', 'UNDER_REVIEW'), ('UNDER_REVIEW', 'UNDER_REVIEW'),
                                        ('UNDER_REVIEW', 'PENDING_CLOSURE'), ('PENDING_CLOSURE', 'UNDER_REVIEW'),
                                        ('PENDING_CLOSURE', 'CLOSED')) THEN
        RAISE EXCEPTION 'aml_case cannot go from % to %', OLD.status, NEW.status;
    END IF;
    IF NEW.status = 'CLOSED'
        AND ROW(NEW.assigned_to, NEW.proposed_outcome, NEW.proposed_reason, NEW.proposed_by, NEW.proposed_at)
            IS DISTINCT FROM ROW(OLD.assigned_to, OLD.proposed_outcome, OLD.proposed_reason, OLD.proposed_by,
                OLD.proposed_at) THEN
        RAISE EXCEPTION 'an aml_case closes as it was proposed';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_case_change_tg BEFORE UPDATE OR DELETE ON aml_case
    FOR EACH ROW EXECUTE FUNCTION aml_case_change_is_allowed();
CREATE TRIGGER aml_case_no_truncate_tg BEFORE TRUNCATE ON aml_case
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

-- The second person (ADR-0032), enforced here too: whoever worked on a case, at any time, does not decide on it.
CREATE FUNCTION aml_case_step_is_allowed() RETURNS trigger AS $$
BEGIN
    IF NEW.action IN ('CLOSURE_RETURNED', 'CLOSED')
        AND EXISTS (SELECT 1 FROM aml_case_step
                     WHERE case_id = NEW.case_id AND actor = NEW.actor
                       AND action NOT IN ('REPEATS_COLLECTED', 'CLOSURE_RETURNED', 'CLOSED')) THEN
        RAISE EXCEPTION 'a closure is decided by someone who has not worked on the case';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER aml_case_step_four_eyes_tg BEFORE INSERT ON aml_case_step
    FOR EACH ROW EXECUTE FUNCTION aml_case_step_is_allowed();
CREATE TRIGGER aml_case_step_append_only_tg BEFORE UPDATE OR DELETE ON aml_case_step
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_case_step_no_truncate_tg BEFORE TRUNCATE ON aml_case_step
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_case_alert_append_only_tg BEFORE UPDATE OR DELETE ON aml_case_alert
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_case_alert_no_truncate_tg BEFORE TRUNCATE ON aml_case_alert
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();
