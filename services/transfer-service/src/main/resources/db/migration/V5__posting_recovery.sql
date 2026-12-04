-- Retries of postings whose outcome was unknown (ADR-0005). One row per transfer that needed at least one retry; the
-- transfer row stays as the domain sees it. Rows are kept after the transfer settles, as a record of the retries.
CREATE TABLE transfer_posting_recovery (
    transfer_id     UUID        PRIMARY KEY REFERENCES transfer (id),
    attempts        INT         NOT NULL CHECK (attempts > 0),
    last_attempt_at TIMESTAMPTZ NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL
);

-- The recovery job reads APPROVED transfers oldest first; few transfers are APPROVED at any time.
CREATE INDEX transfer_approved_ix ON transfer (approved_at, id) WHERE status = 'APPROVED';
