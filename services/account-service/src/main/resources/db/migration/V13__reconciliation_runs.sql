-- ShedLock (ADR-0008): one row per scheduled job that must run once per cluster; the instance that holds a row until
-- lock_until runs the job. The times come from the database clock (usingDbTime), so skewed clocks still agree.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

-- The nightly reconciliation (ADR-0023). A run is written once, when it has finished, with its counts per check; its
-- findings are lines of their own. Both tables are evidence for auditors, so they are append-only like the ledger.
CREATE TABLE reconciliation_run (
    id                  UUID        PRIMARY KEY,
    started_at          TIMESTAMPTZ NOT NULL,
    finished_at         TIMESTAMPTZ NOT NULL,
    -- Always a system actor (ADR-0008): no user starts a run.
    actor               VARCHAR(64) NOT NULL CHECK (actor LIKE 'system:%'),
    accounts_checked    BIGINT      NOT NULL CHECK (accounts_checked >= 0),
    postings_checked    BIGINT      NOT NULL CHECK (postings_checked >= 0),
    account_imbalances  INTEGER     NOT NULL CHECK (account_imbalances >= 0),
    currency_imbalances INTEGER     NOT NULL CHECK (currency_imbalances >= 0),
    posting_imbalances  INTEGER     NOT NULL CHECK (posting_imbalances >= 0),
    CONSTRAINT reconciliation_run_finishes_after_start_ck CHECK (finished_at >= started_at)
);

-- Newest first: the latest run feeds the metric at every scrape, and the runs are listed newest first.
CREATE INDEX reconciliation_run_finished_ix ON reconciliation_run (finished_at DESC, id DESC);

-- One line per difference. The subject is an identifier (account id, currency code or posting id), never an IBAN or a
-- name. expected is what double entry requires, recorded what the books hold.
CREATE TABLE reconciliation_imbalance (
    run_id      UUID           NOT NULL REFERENCES reconciliation_run (id),
    line_number INTEGER        NOT NULL CHECK (line_number > 0),
    check_type  VARCHAR(32)    NOT NULL CHECK (check_type IN ('ACCOUNT_BALANCE', 'CURRENCY_TOTAL', 'POSTING_TOTAL')),
    subject     VARCHAR(64)    NOT NULL,
    currency    VARCHAR(3)     NOT NULL,
    expected    NUMERIC(19, 2) NOT NULL,
    recorded    NUMERIC(19, 2) NOT NULL,
    PRIMARY KEY (run_id, line_number),
    CONSTRAINT reconciliation_imbalance_has_difference_ck CHECK (expected <> recorded)
);

-- Every ledger line with its signed amount, credits positive and debits negative, as the balance reader counts them
-- (JdbcBalanceReader): the reconciliation's checks add these up per account, per currency and per posting.
CREATE VIEW ledger_signed_line AS
SELECT id, posting_id, account_id, currency,
       CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END AS signed_amount
  FROM ledger_entry;

-- table_is_append_only() comes from V5.
CREATE TRIGGER reconciliation_run_append_only_tg
    BEFORE UPDATE OR DELETE ON reconciliation_run
    FOR EACH ROW EXECUTE FUNCTION table_is_append_only();
CREATE TRIGGER reconciliation_run_no_truncate_tg
    BEFORE TRUNCATE ON reconciliation_run
    FOR EACH STATEMENT EXECUTE FUNCTION table_is_append_only();
CREATE TRIGGER reconciliation_imbalance_append_only_tg
    BEFORE UPDATE OR DELETE ON reconciliation_imbalance
    FOR EACH ROW EXECUTE FUNCTION table_is_append_only();
CREATE TRIGGER reconciliation_imbalance_no_truncate_tg
    BEFORE TRUNCATE ON reconciliation_imbalance
    FOR EACH STATEMENT EXECUTE FUNCTION table_is_append_only();
