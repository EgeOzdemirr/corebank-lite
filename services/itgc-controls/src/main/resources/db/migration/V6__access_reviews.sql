-- The access review campaign (ADR-0033): reviewers decide, account by account, whether each person keeps the access they
-- have. Every row is evidence and is never changed or removed. A review's status is derived from its decisions.
CREATE TABLE itgc_access_review (
    id        UUID        PRIMARY KEY,
    opened_by VARCHAR(64) NOT NULL CHECK (opened_by <> ''),
    opened_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX itgc_access_review_latest_ix ON itgc_access_review (opened_at DESC, id DESC);

-- The accounts as they were when the review was opened.
CREATE TABLE itgc_access_review_account (
    review_id   UUID          NOT NULL REFERENCES itgc_access_review (id),
    account_id  VARCHAR(255)  NOT NULL,
    login       VARCHAR(255)  NOT NULL,
    enabled     BOOLEAN       NOT NULL,
    -- In ascending order, separated by a blank; empty if it has none.
    realm_roles VARCHAR(2000) NOT NULL,
    -- From the human resources list; both NULL if the account is nobody's.
    employee_id VARCHAR(64),
    title       VARCHAR(255),
    PRIMARY KEY (review_id, account_id),
    CHECK ((employee_id IS NULL) = (title IS NULL))
);

CREATE TABLE itgc_access_decision (
    review_id  UUID         NOT NULL,
    account_id VARCHAR(255) NOT NULL,
    verdict    VARCHAR(8)   NOT NULL CHECK (verdict IN ('KEEP', 'REMOVE')),
    -- Stays here: neither the event nor a log carries it.
    reason     VARCHAR(500) NOT NULL CHECK (length(reason) >= 10),
    decided_by VARCHAR(64)  NOT NULL,
    decided_at TIMESTAMPTZ  NOT NULL,
    -- One decision per account and review.
    PRIMARY KEY (review_id, account_id),
    FOREIGN KEY (review_id, account_id) REFERENCES itgc_access_review_account (review_id, account_id),
    CONSTRAINT itgc_access_decision_not_own_ck CHECK (decided_by <> account_id)
);

CREATE INDEX itgc_access_decision_latest_ix ON itgc_access_decision (account_id, decided_at DESC);

-- Nobody decides on their own access, whatever the application says: the check above compares the accounts, this trigger
-- the people. An employee may have two accounts, so whoever decides must be a known employee of the same review.
CREATE FUNCTION itgc_access_decision_is_somebody_elses() RETURNS trigger AS $$
DECLARE
    reviewer_employee VARCHAR;
BEGIN
    SELECT employee_id INTO reviewer_employee FROM itgc_access_review_account
        WHERE review_id = NEW.review_id AND account_id = NEW.decided_by;
    IF reviewer_employee IS NULL THEN
        RAISE EXCEPTION 'who decides on access must be an employee in the same review';
    END IF;
    IF EXISTS (SELECT 1 FROM itgc_access_review_account
               WHERE review_id = NEW.review_id AND account_id = NEW.account_id AND employee_id = reviewer_employee) THEN
        RAISE EXCEPTION 'nobody decides on their own access';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER itgc_access_decision_not_own_tg
    BEFORE INSERT ON itgc_access_decision
    FOR EACH ROW EXECUTE FUNCTION itgc_access_decision_is_somebody_elses();

CREATE TRIGGER itgc_access_review_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_access_review
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_access_review_no_truncate_tg
    BEFORE TRUNCATE ON itgc_access_review
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_access_review_account_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_access_review_account
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_access_review_account_no_truncate_tg
    BEFORE TRUNCATE ON itgc_access_review_account
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_access_decision_append_only_tg
    BEFORE UPDATE OR DELETE ON itgc_access_decision
    FOR EACH ROW EXECUTE FUNCTION itgc_record_is_append_only();

CREATE TRIGGER itgc_access_decision_no_truncate_tg
    BEFORE TRUNCATE ON itgc_access_decision
    FOR EACH STATEMENT EXECUTE FUNCTION itgc_record_is_append_only();
